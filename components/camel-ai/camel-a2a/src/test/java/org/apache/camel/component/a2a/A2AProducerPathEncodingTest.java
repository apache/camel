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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.a2a.model.AgentCapabilities;
import org.apache.camel.component.a2a.model.AgentCard;
import org.apache.camel.component.a2a.model.Task;
import org.apache.camel.component.a2a.model.TaskPushNotificationConfig;
import org.apache.camel.component.a2a.model.TaskState;
import org.apache.camel.component.a2a.model.TaskStatus;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServer;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The producer percent-encodes the task id and the push config id as path segments of the HTTP+JSON binding, and the
 * camel-a2a consumer reads them back. With dataFormat RAW, TASK_LIST does not keep the next page token of a previous
 * call.
 */
class A2AProducerPathEncodingTest extends CamelTestSupport {

    private static final String ODD_TASK_ID = "a b/c:d?e#f%g+é";
    private static final String ODD_TASK_ID_ENCODED = "a%20b%2Fc%3Ad%3Fe%23f%25g%2B%C3%A9";
    private static final String ODD_CONFIG_ID = "cfg/1:x";
    // a task id with a colon is read as taskId:configId by PUSH_CONFIG_GET and PUSH_CONFIG_DELETE
    private static final String ODD_TASK_ID_WITHOUT_COLON = "a b/c?e#f%g+é";
    private static final String TASK_JSON
            = "{\"id\":\"task-1\",\"contextId\":\"ctx-1\",\"status\":{\"state\":\"TASK_STATE_WORKING\"}}";
    private static final String PUSH_CONFIG_JSON
            = "{\"id\":\"cfg\",\"taskId\":\"task-1\",\"url\":\"https://example.com/hook\"}";

    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();
    private static HttpServer server;
    private static int port;

    @BeforeAll
    static void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        port = server.getAddress().getPort();
        server.createContext("/.well-known/agent-card.json", exchange -> respond(exchange,
                "{\"name\":\"Path Agent\",\"version\":\"1.0.0\",\"supportedInterfaces\":[{\"url\":\"http://localhost:"
                                                                                           + port
                                                                                           + "\",\"protocolBinding\":\"HTTP+JSON\"}]}"));
        server.createContext("/tasks", exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            REQUESTS.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getRawPath()
                         + (query != null ? "?" + query : ""));
            String path = exchange.getRequestURI().getRawPath();
            if ("/tasks".equals(path)) {
                respond(exchange, "{\"tasks\":[" + TASK_JSON + "]}");
            } else if (path.endsWith("/pushNotificationConfigs")) {
                respond(exchange, "POST".equals(exchange.getRequestMethod()) ? PUSH_CONFIG_JSON : "{\"configs\":[]}");
            } else if (path.contains("/pushNotificationConfigs/")) {
                respond(exchange, PUSH_CONFIG_JSON);
            } else {
                respond(exchange, TASK_JSON);
            }
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @BeforeEach
    void clearRequests() {
        REQUESTS.clear();
    }

    @Test
    void taskIdIsEncodedAsOnePathSegment() throws Exception {
        for (String operation : List.of("TASK_GET", "TASK_CANCEL", "PUSH_CONFIG_LIST")) {
            Exchange exchange = template.request(uri("operation=" + operation),
                    e -> e.getMessage().setHeader(A2AConstants.TASK_ID, ODD_TASK_ID));
            assertThat(exchange.getException()).as(operation).isNull();
        }
        Exchange create = template.request(uri("operation=PUSH_CONFIG_CREATE"), e -> {
            e.getMessage().setHeader(A2AConstants.TASK_ID, ODD_TASK_ID);
            TaskPushNotificationConfig pushConfig = new TaskPushNotificationConfig();
            pushConfig.setUrl("https://example.com/hook");
            e.getMessage().setBody(pushConfig);
        });
        assertThat(create.getException()).as("PUSH_CONFIG_CREATE").isNull();
        // RAW: the body is the response stream, and the stub does not answer with events
        Exchange subscribe = template.request(rawUri("operation=TASK_SUBSCRIBE"),
                e -> e.getMessage().setHeader(A2AConstants.TASK_ID, ODD_TASK_ID));
        assertThat(subscribe.getException()).as("TASK_SUBSCRIBE").isNull();
        subscribe.getMessage().getBody(InputStream.class).close();

        assertThat(REQUESTS).containsExactly(
                "GET /tasks/" + ODD_TASK_ID_ENCODED,
                "POST /tasks/" + ODD_TASK_ID_ENCODED + ":cancel",
                "GET /tasks/" + ODD_TASK_ID_ENCODED + "/pushNotificationConfigs",
                "POST /tasks/" + ODD_TASK_ID_ENCODED + "/pushNotificationConfigs",
                "POST /tasks/" + ODD_TASK_ID_ENCODED + ":subscribe");
    }

    @Test
    void taskIdAndPushConfigIdAreEncodedEachOnItsOwn() {
        Exchange fromHeaders = template.request(uri("operation=PUSH_CONFIG_GET"), e -> {
            e.getMessage().setHeader(A2AConstants.TASK_ID, "task 1");
            e.getMessage().setHeader(A2AConstants.PUSH_CONFIG_ID, ODD_CONFIG_ID);
        });
        Exchange combined = template.request(uri("operation=PUSH_CONFIG_DELETE"), e -> {
            e.getMessage().setHeader(A2AConstants.TASK_ID, "task 1:" + ODD_CONFIG_ID);
        });

        assertThat(fromHeaders.getException()).isNull();
        assertThat(combined.getException()).isNull();
        assertThat(REQUESTS).containsExactly(
                "GET /tasks/task%201/pushNotificationConfigs/cfg%2F1%3Ax",
                "DELETE /tasks/task%201/pushNotificationConfigs/cfg%2F1%3Ax");
    }

    @Test
    void plainIdsAreNotChanged() {
        // control: passes with and without the encoding
        Exchange exchange = template.request(uri("operation=PUSH_CONFIG_GET"), e -> {
            e.getMessage().setHeader(A2AConstants.TASK_ID, "task-1_A.b~2");
            e.getMessage().setHeader(A2AConstants.PUSH_CONFIG_ID, "cfg-1");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(REQUESTS).containsExactly("GET /tasks/task-1_A.b~2/pushNotificationConfigs/cfg-1");
    }

    @Test
    void rawTaskListRemovesTheNextPageTokenOfAnEarlierCall() {
        Exchange exchange = template.request(rawUri("operation=TASK_LIST"),
                e -> e.getMessage().setHeader(A2AConstants.LIST_NEXT_PAGE_TOKEN, "page-of-an-earlier-call"));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody(String.class)).contains("\"tasks\"");
        assertThat(exchange.getMessage().getHeaders()).doesNotContainKey(A2AConstants.LIST_NEXT_PAGE_TOKEN);
    }

    @Test
    void idsWithReservedCharactersReachTheCamelA2AConsumer() throws Exception {
        try (CamelContext agent = new DefaultCamelContext()) {
            VertxPlatformHttpServer agentServer = startAgent(agent);
            A2AEndpoint consumerEndpoint = (A2AEndpoint) agent.getRoute("agent").getEndpoint();
            consumerEndpoint.getTaskStore().put(ODD_TASK_ID, workingTask(ODD_TASK_ID));
            TaskPushNotificationConfig pushConfig = new TaskPushNotificationConfig();
            pushConfig.setId(ODD_CONFIG_ID);
            pushConfig.setUrl("https://example.com/webhook");
            consumerEndpoint.getTaskStore().put(ODD_TASK_ID_WITHOUT_COLON, workingTask(ODD_TASK_ID_WITHOUT_COLON));
            consumerEndpoint.getTaskStore().putPushConfig(ODD_TASK_ID_WITHOUT_COLON, pushConfig);

            String card = agentCardUri(agentServer);
            ProducerTemplate producer = agent.createProducerTemplate();

            Exchange getTask = producer.request(card + "&operation=TASK_GET",
                    e -> e.getMessage().setHeader(A2AConstants.TASK_ID, ODD_TASK_ID));
            assertThat(getTask.getException()).isNull();
            assertThat(getTask.getMessage().getBody(Task.class).id()).isEqualTo(ODD_TASK_ID);

            Exchange getConfig = producer.request(card + "&operation=PUSH_CONFIG_GET", e -> {
                e.getMessage().setHeader(A2AConstants.TASK_ID, ODD_TASK_ID_WITHOUT_COLON);
                e.getMessage().setHeader(A2AConstants.PUSH_CONFIG_ID, ODD_CONFIG_ID);
            });
            assertThat(getConfig.getException()).isNull();
            assertThat(getConfig.getMessage().getBody(TaskPushNotificationConfig.class).getId()).isEqualTo(ODD_CONFIG_ID);
        }
    }

    @Test
    void taskIdWithColonReachesTheCamelA2AConsumer() throws Exception {
        // no space, so the path is valid without encoding too, but then the consumer reads the task id t
        try (CamelContext agent = new DefaultCamelContext()) {
            VertxPlatformHttpServer agentServer = startAgent(agent);
            A2AEndpoint consumerEndpoint = (A2AEndpoint) agent.getRoute("agent").getEndpoint();
            consumerEndpoint.getTaskStore().put("t:1", workingTask("t:1"));

            Exchange getTask = agent.createProducerTemplate().request(agentCardUri(agentServer) + "&operation=TASK_GET",
                    e -> e.getMessage().setHeader(A2AConstants.TASK_ID, "t:1"));
            assertThat(getTask.getException()).isNull();
            assertThat(getTask.getMessage().getBody(Task.class).id()).isEqualTo("t:1");
        }
    }

    private static VertxPlatformHttpServer startAgent(CamelContext agent) throws Exception {
        VertxPlatformHttpServerConfiguration conf = new VertxPlatformHttpServerConfiguration();
        conf.setBindPort(0);
        VertxPlatformHttpServer agentServer = new VertxPlatformHttpServer(conf);
        AgentCapabilities capabilities = new AgentCapabilities();
        capabilities.setPushNotifications(true);

        agent.getShutdownStrategy().setTimeout(5);
        agent.addService(agentServer);
        agent.getComponent("platform-http");
        agent.getRegistry().bind("pathAgentCard", AgentCard.builder().setCapabilities(capabilities).build());
        agent.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:path-agent?name=PathAgent&version=1.0.0&validateAuth=false&agentCard=#pathAgentCard")
                        .routeId("agent")
                        .setBody(constant("done"));
            }
        });
        agent.start();
        return agentServer;
    }

    private static Task workingTask(String id) {
        return Task.builder()
                .id(id)
                .contextId("ctx-path")
                .status(new TaskStatus(TaskState.WORKING))
                .build();
    }

    private static String agentCardUri(VertxPlatformHttpServer agentServer) {
        return "a2a:http://localhost:" + agentServer.getPort() + "/.well-known/agent-card.json?dataFormat=POJO";
    }

    private String uri(String options) {
        return "a2a:http://localhost:" + port + "/.well-known/agent-card.json?dataFormat=POJO&" + options;
    }

    private String rawUri(String options) {
        return "a2a:http://localhost:" + port + "/.well-known/agent-card.json?dataFormat=RAW&" + options;
    }

    private static void respond(HttpExchange exchange, String body) throws IOException {
        exchange.getRequestBody().readAllBytes();
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", A2AConstants.CONTENT_TYPE);
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
