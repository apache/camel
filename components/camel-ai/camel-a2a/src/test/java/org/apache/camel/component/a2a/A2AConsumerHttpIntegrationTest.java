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
package org.apache.camel.component.a2a;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.a2a.model.Artifact;
import org.apache.camel.component.a2a.model.Task;
import org.apache.camel.component.a2a.model.TaskState;
import org.apache.camel.component.a2a.model.TextPart;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServer;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class A2AConsumerHttpIntegrationTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private VertxPlatformHttpServer server;
    private CamelContext context;
    private HttpClient http;

    @BeforeEach
    void setUp() {
        http = HttpClient.newHttpClient();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (context != null) {
            context.stop();
        }
    }

    private CamelContext createContext() throws Exception {
        VertxPlatformHttpServerConfiguration conf = new VertxPlatformHttpServerConfiguration();
        conf.setBindPort(0);
        CamelContext ctx = new DefaultCamelContext();
        ctx.getShutdownStrategy().setTimeout(5);
        server = new VertxPlatformHttpServer(conf);
        ctx.addService(server);
        // Trigger platform-http component creation so RestConsumerFactory is discoverable
        ctx.getComponent("platform-http");
        return ctx;
    }

    private String baseUrl() {
        return "http://localhost:" + server.getPort();
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(
                HttpRequest.newBuilder().uri(URI.create(baseUrl() + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return post(path, body, A2AConstants.CONTENT_TYPE);
    }

    private HttpResponse<String> post(String path, String body, String contentType) throws Exception {
        return http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl() + path))
                        .header("Content-Type", contentType)
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> delete(String path) throws Exception {
        return http.send(
                HttpRequest.newBuilder().uri(URI.create(baseUrl() + path)).DELETE().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "/agents/stock" })
    void restDiscoveryAdvertisesMountPath(String mountPath) throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:test-agent?name=TestAgent&version=1.0.0&description=Integration+test+agent&basePath=" + mountPath)
                        .setBody(constant("echo"));
            }
        });
        context.start();

        HttpResponse<String> response = get(mountPath + "/.well-known/agent-card.json");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().allValues("Vary")).contains("*");
        JsonNode card = MAPPER.readTree(response.body());
        assertThat(card.get("name").asString()).isEqualTo("TestAgent");
        assertThat(card.get("version").asString()).isEqualTo("1.0.0");
        JsonNode interfaces = card.get("supportedInterfaces");
        assertThat(interfaces.size()).isOne();
        assertThat(interfaces.get(0).get("url").asString()).isEqualTo(baseUrl() + mountPath);
        assertThat(interfaces.get(0).get("protocolBinding").asString()).isEqualTo("HTTP+JSON");
        assertThat(interfaces.get(0).get("protocolVersion").asString()).isEqualTo("1.0");
    }

    @Test
    void discoveryErrorVariesWithRequestUrl() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:test-agent?protocolBinding=JSONRPC").setBody(constant("echo"));
            }
        });
        context.start();

        // Vert.x also dispatches the trailing slash to the card handler.
        HttpResponse<String> response = get("/.well-known/agent-card.json/");
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(MAPPER.readTree(response.body()).get("error").get("message").asString()).contains("supportedInterfaces");
        assertThat(response.headers().allValues("Vary")).contains("*");
    }

    @Test
    void discoveryPreservesDeclaredInterfaces() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:classpath:cards/test-agent-card.json?protocolBinding=JSONRPC")
                        .setBody(constant("echo"));
            }
        });
        context.start();

        HttpResponse<String> response = get("/.well-known/agent-card.json");
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode interfaces = MAPPER.readTree(response.body()).get("supportedInterfaces");
        assertThat(interfaces.size()).isOne();
        assertThat(interfaces.get(0).get("url").asString()).isEqualTo("https://weather.example.com");
        assertThat(interfaces.get(0).get("protocolBinding").asString()).isEqualTo("HTTP+JSON");
    }

    @Test
    void sendMessageViaRest() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:test-agent?name=EchoAgent&version=1.0.0&validateAuth=false")
                        .setBody(constant("Echo response"));
            }
        });
        context.start();

        HttpResponse<String> response = post("/message:send",
                "{\"message\":{\"messageId\":\"msg-1\",\"role\":\"user\",\"parts\":[{\"text\":\"Hello\"}]}}");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.has("task")).isTrue();
        assertThat(body.get("task").get("id").asString()).isNotEmpty();
        assertThat(body.get("task").get("contextId").asString()).isNotEmpty();
    }

    @Test
    void sendMessageViaRestProvidesTaskContextToSubTask() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:test-agent?name=StrictAgent&version=1.0.0&validateAuth=false")
                        .a2aSubTask()
                        .failIfNoTaskContext(true)
                        .emitBefore("Working on ${body}")
                        .setBody(simple("Strict ${body}"))
                        .end();
            }
        });
        context.start();

        HttpResponse<String> response = post("/message:send",
                "{\"message\":{\"messageId\":\"msg-strict\",\"role\":\"user\",\"parts\":[{\"text\":\"Hello\"}]}}");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode task = MAPPER.readTree(response.body()).get("task");
        assertThat(task.get("id").asString()).isNotEmpty();
        assertThat(task.get("status").get("state").asString()).isEqualTo("TASK_STATE_COMPLETED");
        assertThat(task.get("status").get("message").get("parts").get(0).get("text").asString()).isEqualTo("Strict Hello");
    }

    @Test
    void getTaskViaRest() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:test-agent?name=TaskAgent&version=1.0.0&validateAuth=false")
                        .setBody(constant("response"));
            }
        });
        context.start();

        HttpResponse<String> createResp = post("/message:send",
                "{\"message\":{\"messageId\":\"msg-get\",\"role\":\"user\",\"parts\":[{\"text\":\"Hi\"}]}}");
        String taskId = MAPPER.readTree(createResp.body()).get("task").get("id").asString();

        HttpResponse<String> getResp = get("/tasks/" + taskId);

        assertThat(getResp.statusCode()).isEqualTo(200);
        assertThat(MAPPER.readTree(getResp.body()).get("id").asString()).isEqualTo(taskId);
    }

    @Test
    void getTaskReturns404() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:test-agent?name=TaskAgent&version=1.0.0&validateAuth=false")
                        .setBody(constant("response"));
            }
        });
        context.start();

        HttpResponse<String> response = get("/tasks/nonexistent");

        assertThat(response.statusCode()).isEqualTo(404);
        JsonNode error = MAPPER.readTree(response.body()).get("error");
        assertThat(error.get("details").get(0).get("reason").asString()).isEqualTo("TASK_NOT_FOUND");
    }

    @Test
    void cancelTaskViaRest() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:test-agent?name=CancelAgent&version=1.0.0&returnImmediately=true&asyncTimeout=30000&validateAuth=false")
                        .delay(10000)
                        .setBody(constant("in progress"));
            }
        });
        context.start();

        HttpResponse<String> createResp = post("/message:send",
                "{\"message\":{\"messageId\":\"msg-cancel\",\"role\":\"user\",\"parts\":[{\"text\":\"work\"}]}}");
        String taskId = MAPPER.readTree(createResp.body()).get("task").get("id").asString();

        HttpResponse<String> cancelResp = post("/tasks/" + taskId + ":cancel", "");

        assertThat(cancelResp.statusCode()).isEqualTo(200);
        JsonNode task = MAPPER.readTree(cancelResp.body());
        assertThat(task.get("id").asString()).isEqualTo(taskId);
        assertThat(task.get("status").get("state").asString()).isEqualTo("TASK_STATE_CANCELED");
    }

    @Test
    void listTasksViaRest() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:test-agent?name=ListAgent&version=1.0.0&validateAuth=false")
                        .setBody(constant("done"));
            }
        });
        context.start();

        for (int i = 0; i < 2; i++) {
            post("/message:send",
                    "{\"message\":{\"messageId\":\"msg-list-" + i
                                  + "\",\"role\":\"user\",\"parts\":[{\"text\":\"item\"}]}}");
        }

        HttpResponse<String> listResp = get("/tasks");

        assertThat(listResp.statusCode()).isEqualTo(200);
        JsonNode root = MAPPER.readTree(listResp.body());
        assertThat(root.isObject()).isTrue();
        JsonNode tasks = root.get("tasks");
        assertThat(tasks).isNotNull();
        assertThat(tasks.isArray()).isTrue();
        assertThat(tasks.size()).isEqualTo(2);
    }

    @Test
    void sendMessageViaJsonRpc() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:test-agent?basePath=/agents/stock&protocolBinding=jsonrpc&validateAuth=false")
                        .setBody(constant("JSON-RPC echo"));
            }
        });
        context.start();

        String jsonRpcRequest = "{\"jsonrpc\":\"2.0\",\"method\":\"SendMessage\","
                                + "\"params\":{\"message\":{\"messageId\":\"msg-jrpc\","
                                + "\"role\":\"user\",\"parts\":[{\"text\":\"Hello JSON-RPC\"}]}},"
                                + "\"id\":\"req-1\"}";

        HttpResponse<String> discovery = get("/agents/stock/.well-known/agent-card.json?view=full");
        assertThat(discovery.statusCode()).isEqualTo(200);
        JsonNode iface = MAPPER.readTree(discovery.body()).get("supportedInterfaces").get(0);
        assertThat(iface.get("protocolBinding").asString()).isEqualTo("JSONRPC");
        URI advertised = URI.create(iface.get("url").asString());
        assertThat(advertised.toString()).isEqualTo(baseUrl() + "/agents/stock/");

        HttpResponse<String> response = http.send(HttpRequest.newBuilder(advertised)
                .header("Content-Type", A2AConstants.JSONRPC_CONTENT_TYPE)
                .POST(HttpRequest.BodyPublishers.ofString(jsonRpcRequest)).build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.get("jsonrpc").asString()).isEqualTo("2.0");
        assertThat(body.get("result").get("task").get("id").asString()).isNotEmpty();
        assertThat(body.get("id").asString()).isEqualTo("req-1");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void sendMessagePreservesEmittedArtifacts(boolean returnImmediately) throws Exception {
        Artifact stock = Artifact.builder().artifactId("stock").parts(List.of(new TextPart("12 bottles"))).build();
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:stock?protocolBinding=JSONRPC&validateAuth=false")
                        .process(exchange -> A2AProgress.emitArtifact(exchange, stock, false, true))
                        .setBody(constant("Stock lookup complete"));
            }
        });
        context.start();

        String params = """
                {"message":{"messageId":"lookup","role":"user","parts":[{"text":"Check stock"}]},
                 "configuration":{"returnImmediately":%s}}
                """.formatted(returnImmediately);
        Task reply = MAPPER.treeToValue(jsonRpc("SendMessage", params).get("task"), Task.class);
        if (returnImmediately) {
            assertThat(reply.status().state()).isEqualTo(TaskState.SUBMITTED);
        } else {
            assertThat(reply.status().state()).isEqualTo(TaskState.COMPLETED);
            assertThat(reply.artifacts()).containsExactly(stock);
        }

        String taskParams = MAPPER.writeValueAsString(Map.of("id", reply.id()));
        Task completed = await().atMost(10, TimeUnit.SECONDS).until(
                () -> MAPPER.treeToValue(jsonRpc("GetTask", taskParams), Task.class),
                task -> task.status().state() == TaskState.COMPLETED);
        assertThat(completed.artifacts()).containsExactly(stock);
    }

    private JsonNode jsonRpc(String method, String params) throws Exception {
        String request = """
                {"jsonrpc":"2.0","id":"req-1","method":"%s","params":%s}
                """.formatted(method, params);
        HttpResponse<String> response = post("/", request, A2AConstants.JSONRPC_CONTENT_TYPE);
        assertThat(response.statusCode()).isEqualTo(200);
        return MAPPER.readTree(response.body()).required("result");
    }

    @Test
    void agentCardPublicWhenAuthEnabled() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:test-agent?name=SecureAgent&version=1.0.0&validateAuth=true&apiKey=secret-key")
                        .setBody(constant("secured"));
            }
        });
        context.start();

        HttpResponse<String> response = get("/.well-known/agent-card.json");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(MAPPER.readTree(response.body()).get("name").asString()).isEqualTo("SecureAgent");
    }

    @Test
    void pushConfigCrudViaRest() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:classpath:cards/push-agent-card.json?validateAuth=false")
                        .setBody(constant("push response"));
            }
        });
        context.start();

        HttpResponse<String> createTaskResp = post("/message:send",
                "{\"message\":{\"messageId\":\"msg-push\",\"role\":\"user\",\"parts\":[{\"text\":\"push\"}]}}");
        String taskId = MAPPER.readTree(createTaskResp.body()).get("task").get("id").asString();

        HttpResponse<String> createConfigResp = post(
                "/tasks/" + taskId + "/pushNotificationConfigs",
                "{\"url\":\"https://example.com/webhook\"}");
        assertThat(createConfigResp.statusCode()).isEqualTo(200);
        String configId = MAPPER.readTree(createConfigResp.body()).get("id").asString();
        assertThat(configId).isNotEmpty();

        HttpResponse<String> listResp = get("/tasks/" + taskId + "/pushNotificationConfigs");
        assertThat(MAPPER.readTree(listResp.body()).size()).isEqualTo(1);

        HttpResponse<String> getResp = get("/tasks/" + taskId + "/pushNotificationConfigs/" + configId);
        assertThat(getResp.statusCode()).isEqualTo(200);
        assertThat(MAPPER.readTree(getResp.body()).get("id").asString()).isEqualTo(configId);

        HttpResponse<String> deleteResp = delete("/tasks/" + taskId + "/pushNotificationConfigs/" + configId);
        assertThat(deleteResp.statusCode()).isEqualTo(200);

        HttpResponse<String> getAfterDelete = get("/tasks/" + taskId + "/pushNotificationConfigs/" + configId);
        assertThat(getAfterDelete.statusCode()).isEqualTo(404);
    }

    @Test
    void authRejectionReturns401() throws Exception {
        context = createContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:classpath:cards/secure-agent-card.json?apiKey=secret-key")
                        .setBody(constant("secured"));
            }
        });
        context.start();

        HttpResponse<String> response = post("/message:send",
                "{\"message\":{\"messageId\":\"msg-noauth\",\"role\":\"user\",\"parts\":[{\"text\":\"No auth\"}]}}");

        assertThat(response.statusCode()).isEqualTo(401);
        JsonNode error = MAPPER.readTree(response.body()).get("error");
        assertThat(error.get("details").get(0).get("reason").asString()).isEqualTo("AUTHENTICATION");
    }
}
