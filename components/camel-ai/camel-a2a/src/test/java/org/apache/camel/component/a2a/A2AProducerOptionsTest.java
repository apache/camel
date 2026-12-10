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
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CatalogCamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.component.a2a.model.StreamResponse;
import org.apache.camel.component.a2a.model.TaskPushNotificationConfig;
import org.apache.camel.component.a2a.model.TaskState;
import org.apache.camel.component.a2a.streaming.SseEventIterator;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The historyLength and asyncTimeout options of the producer, the push config id of PUSH_CONFIG_GET and
 * PUSH_CONFIG_DELETE with HTTP+JSON, the next page token of TASK_LIST, and the labels of the options and headers.
 */
class A2AProducerOptionsTest extends CamelTestSupport {

    private static final String TASK_JSON
            = "{\"id\":\"task-1\",\"contextId\":\"ctx-1\",\"status\":{\"state\":\"TASK_STATE_WORKING\"}}";

    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();
    private static final List<String> BODIES = new CopyOnWriteArrayList<>();
    private static HttpServer server;
    private static int port;

    @BeforeAll
    static void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        port = server.getAddress().getPort();
        server.createContext("/.well-known/agent-card.json", exchange -> respond(exchange, "application/json",
                "{\"name\":\"Options Agent\",\"version\":\"1.0.0\",\"supportedInterfaces\":[{\"url\":\"http://localhost:"
                                                                                                               + port
                                                                                                               + "\",\"protocolBinding\":\"HTTP+JSON\"}]}"));
        server.createContext("/message:stream", exchange -> {
            record(exchange);
            respond(exchange, A2AConstants.SSE_CONTENT_TYPE, finalStatusEvent());
        });
        server.createContext("/tasks", exchange -> {
            record(exchange);
            String path = exchange.getRequestURI().getRawPath();
            String query = exchange.getRequestURI().getRawQuery();
            if (path.endsWith(":subscribe")) {
                respond(exchange, A2AConstants.SSE_CONTENT_TYPE, finalStatusEvent());
            } else if ("/tasks".equals(path)) {
                String tokens = query != null && query.contains("pageToken=page-2")
                        ? "" : ",\"nextPageToken\":\"page-2\",\"pageSize\":1,\"totalSize\":2";
                respond(exchange, A2AConstants.CONTENT_TYPE, "{\"tasks\":[" + TASK_JSON + "]" + tokens + "}");
            } else if (path.contains("/pushNotificationConfigs/")) {
                respond(exchange, A2AConstants.CONTENT_TYPE, "DELETE".equals(exchange.getRequestMethod())
                        ? "{}"
                        : "{\"id\":\"" + path.substring(path.lastIndexOf('/') + 1)
                          + "\",\"taskId\":\"task-1\",\"url\":\"https://example.com/hook\"}");
            } else if (path.endsWith("/pushNotificationConfigs")) {
                respond(exchange, A2AConstants.CONTENT_TYPE, "{\"configs\":[]}");
            } else {
                respond(exchange, A2AConstants.CONTENT_TYPE, TASK_JSON);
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
        BODIES.clear();
    }

    @Test
    void historyLengthOptionIsSentByTaskGetWithoutHeader() {
        Exchange exchange = template.request(uri("operation=TASK_GET&historyLength=3"),
                e -> e.getMessage().setHeader(A2AConstants.TASK_ID, "task-1"));

        assertThat(exchange.getException()).isNull();
        assertThat(REQUESTS).containsExactly("GET /tasks/task-1?historyLength=3");
    }

    @Test
    void historyLengthHeaderReplacesTheOptionForTaskGet() {
        Exchange exchange = template.request(uri("operation=TASK_GET&historyLength=3"), e -> {
            e.getMessage().setHeader(A2AConstants.TASK_ID, "task-1");
            e.getMessage().setHeader(A2AConstants.HISTORY_LENGTH, 7);
        });

        assertThat(exchange.getException()).isNull();
        assertThat(REQUESTS).containsExactly("GET /tasks/task-1?historyLength=7");
    }

    @Test
    void taskGetWithoutHistoryLengthSendsNoQuery() {
        Exchange exchange = template.request(uri("operation=TASK_GET"),
                e -> e.getMessage().setHeader(A2AConstants.TASK_ID, "task-1"));

        assertThat(exchange.getException()).isNull();
        assertThat(REQUESTS).containsExactly("GET /tasks/task-1");
    }

    @Test
    void historyLengthOptionIsNotSentByTaskSubscribe() {
        Exchange exchange = template.request(uri("operation=TASK_SUBSCRIBE&historyLength=3"),
                e -> e.getMessage().setHeader(A2AConstants.TASK_ID, "task-1"));

        assertThat(exchange.getException()).isNull();
        assertThat(drain(exchange)).hasSize(1);
        assertThat(REQUESTS).containsExactly("POST /tasks/task-1:subscribe");
        assertThat(BODIES).singleElement().asString().doesNotContain("\"historyLength\":3");
    }

    @Test
    void historyLengthOptionIsSentByTaskListWithoutHeader() {
        Exchange exchange = template.request(uri("operation=TASK_LIST&historyLength=3"), e -> {
        });

        assertThat(exchange.getException()).isNull();
        assertThat(REQUESTS).containsExactly("GET /tasks?historyLength=3");
    }

    @Test
    void listHistoryLengthHeaderReplacesTheOptionForTaskList() {
        Exchange exchange = template.request(uri("operation=TASK_LIST&historyLength=3"),
                e -> e.getMessage().setHeader(A2AConstants.LIST_HISTORY_LENGTH, 7));

        assertThat(exchange.getException()).isNull();
        assertThat(REQUESTS).containsExactly("GET /tasks?historyLength=7");
    }

    @Test
    void streamingWorksWithAsyncTimeoutZero() {
        Exchange exchange = template.request(uri("operation=MESSAGE_STREAM&asyncTimeout=0"),
                e -> e.getMessage().setBody("Stream this"));

        assertThat(exchange.getException()).isNull();
        List<StreamResponse> events = drain(exchange);
        assertThat(events).singleElement()
                .satisfies(event -> assertThat(event.getStatusUpdate().status().state()).isEqualTo(TaskState.COMPLETED));
        assertThat(REQUESTS).containsExactly("POST /message:stream");
    }

    @Test
    void pushConfigGetUsesThePushConfigIdHeader() {
        Exchange exchange = template.request(uri("operation=PUSH_CONFIG_GET"), e -> {
            e.getMessage().setHeader(A2AConstants.TASK_ID, "task-1");
            e.getMessage().setHeader(A2AConstants.PUSH_CONFIG_ID, "cfg-1");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(REQUESTS).containsExactly("GET /tasks/task-1/pushNotificationConfigs/cfg-1");
        assertThat(exchange.getMessage().getBody(TaskPushNotificationConfig.class).getId()).isEqualTo("cfg-1");
    }

    @Test
    void pushConfigDeleteUsesThePushConfigIdHeader() {
        Exchange exchange = template.request(uri("operation=PUSH_CONFIG_DELETE"), e -> {
            e.getMessage().setHeader(A2AConstants.TASK_ID, "task-1");
            e.getMessage().setHeader(A2AConstants.PUSH_CONFIG_ID, "cfg-1");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(REQUESTS).containsExactly("DELETE /tasks/task-1/pushNotificationConfigs/cfg-1");
    }

    @Test
    void pushConfigGetKeepsTheTaskIdWrittenAsTaskIdAndConfigId() {
        Exchange exchange = template.request(uri("operation=PUSH_CONFIG_GET"), e -> {
            e.getMessage().setHeader(A2AConstants.TASK_ID, "task-1:cfg-1");
            e.getMessage().setHeader(A2AConstants.PUSH_CONFIG_ID, "cfg-of-an-earlier-call");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(REQUESTS).containsExactly("GET /tasks/task-1/pushNotificationConfigs/cfg-1");
    }

    @Test
    void taskListSetsTheNextPageTokenAndRemovesItOnTheLastPage() {
        Exchange first = template.request(uri("operation=TASK_LIST"), e -> {
        });

        assertThat(first.getException()).isNull();
        assertThat(first.getMessage().getBody(List.class)).hasSize(1);
        assertThat(first.getMessage().getHeader(A2AConstants.LIST_NEXT_PAGE_TOKEN)).isEqualTo("page-2");

        Exchange last = template.request(uri("operation=TASK_LIST"), e -> {
            e.getMessage().setHeader(A2AConstants.LIST_PAGE_TOKEN,
                    first.getMessage().getHeader(A2AConstants.LIST_NEXT_PAGE_TOKEN));
            e.getMessage().setHeader(A2AConstants.LIST_NEXT_PAGE_TOKEN, "page-2");
        });

        assertThat(last.getException()).isNull();
        assertThat(REQUESTS).containsExactly("GET /tasks", "GET /tasks?pageToken=page-2");
        assertThat(last.getMessage().getHeaders()).doesNotContainKey(A2AConstants.LIST_NEXT_PAGE_TOKEN);
    }

    @Test
    void optionAndHeaderLabelsNameTheSideThatUsesThem() throws Exception {
        JsonObject schema = (JsonObject) Jsoner.deserialize(
                ((CatalogCamelContext) context).getComponentParameterJsonSchema("a2a"));
        JsonObject properties = schema.getMap("properties");
        Map<String, String> optionLabels = Map.of(
                "host", "producer",
                "port", "producer",
                "historyLength", "producer",
                "connectTimeout", "advanced",
                "returnImmediately", "consumer",
                "validateAuth", "consumer,security",
                "completedTaskTtl", "consumer,advanced",
                "pushRetryAttempts", "consumer,advanced",
                "pushRetryBackoffMs", "consumer,advanced");
        optionLabels.forEach((name, label) -> assertThat(entry(properties, name).getString("label")).as(name)
                .isEqualTo(label));

        JsonObject headers = schema.getMap("headers");
        List<String> producerHeaders = List.of("CamelA2AHistoryLength", "CamelA2APushConfigId", "CamelA2AListContextId",
                "CamelA2AListPageSize", "CamelA2AListPageToken", "CamelA2AListNextPageToken",
                "CamelA2AListIncludeArtifacts", "CamelA2AListHistoryLength", "CamelA2AListStatusTimestampAfter",
                "CamelA2AListStatus");
        for (String name : producerHeaders) {
            assertThat(entry(headers, name).getString("label")).as(name).isEqualTo("producer");
        }
        assertThat(entry(headers, "CamelA2AReturnImmediately").getBoolean("deprecated")).isTrue();
    }

    private static JsonObject entry(JsonObject parent, String name) {
        JsonObject entry = parent.getMap(name);
        assertThat(entry).as(name).isNotNull();
        return entry;
    }

    private String uri(String options) {
        return "a2a:http://localhost:" + port + "/.well-known/agent-card.json?dataFormat=POJO&" + options;
    }

    private static List<StreamResponse> drain(Exchange exchange) {
        SseEventIterator iterator = exchange.getMessage().getBody(SseEventIterator.class);
        List<StreamResponse> events = new ArrayList<>();
        while (iterator.hasNext()) {
            events.add(iterator.next());
        }
        return events;
    }

    private static String finalStatusEvent() {
        return "data: {\"statusUpdate\":{\"taskId\":\"task-1\",\"status\":{\"state\":\"TASK_STATE_COMPLETED\"},"
               + "\"isFinal\":true}}\n\n";
    }

    private static void record(HttpExchange exchange) throws IOException {
        String query = exchange.getRequestURI().getRawQuery();
        REQUESTS.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getRawPath()
                     + (query != null ? "?" + query : ""));
        BODIES.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    }

    private static void respond(HttpExchange exchange, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
