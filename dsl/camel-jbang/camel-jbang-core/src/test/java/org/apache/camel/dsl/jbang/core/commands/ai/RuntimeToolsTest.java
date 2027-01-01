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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The runtime tools of camel ask and the MCP servers against an integration that answers their actions: what they ask
 * the integration for, and what they answer.
 */
class RuntimeToolsTest {

    private static final long PID = 4712L;

    @TempDir
    Path home;

    private Path previousHome;
    private FakeIntegration integration;
    // the answer of the integration to each action
    private final Map<String, Object> answers = new ConcurrentHashMap<>();

    @BeforeEach
    void start() throws Exception {
        previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
        Files.createDirectories(CommandLineHelper.getCamelDir());
        integration = new FakeIntegration(PID, action -> answers.get(action.getString("action")));
    }

    @AfterEach
    void stop() throws Exception {
        integration.close();
        CommandLineHelper.useHomeDir(previousHome.toString());
    }

    @Test
    void theSourceOfTheRoutes() throws Exception {
        answers.put("source", Map.of("routes", List.of()));

        assertThat(call("get_route_source", Map.of())).isEqualTo("{\"routes\":[]}");
        assertThat(integration.lastAction().getString("filter")).isEqualTo("*");

        call("get_route_source", Map.of("filter", "orders*"));
        assertThat(integration.lastAction().getString("filter")).isEqualTo("orders*");
    }

    @Test
    void theDumpOfTheRoutes() throws Exception {
        answers.put("route-dump", Map.of("routes", List.of()));

        call("get_route_dump", Map.of());
        assertThat(integration.lastAction().getString("filter")).isEqualTo("*");
        assertThat(integration.lastAction().getString("format")).isEqualTo("yaml");

        call("get_route_dump", Map.of("routeId", "orders", "format", "xml"));
        assertThat(integration.lastAction().getString("filter")).isEqualTo("orders");
        assertThat(integration.lastAction().getString("format")).isEqualTo("xml");
    }

    @Test
    void theTimelineAsksForTheSecondsAndTheRoutes() throws Exception {
        answers.put("timeline", Map.of("end", 100, "seconds", 60, "routes", List.of()));

        assertThat(call("get_timeline", Map.of()).toString()).contains("\"routes\"");
        assertThat(integration.lastAction().getString("action")).isEqualTo("timeline");
        assertThat(integration.lastAction().getString("seconds")).isEqualTo("60");
        assertThat(integration.lastAction().containsKey("routeId")).isFalse();
        call("get_timeline", Map.of("seconds", "300", "routeId", "orders*", "exchanges", "false"));
        assertThat(integration.lastAction().getString("seconds")).isEqualTo("300");
        assertThat(integration.lastAction().getString("routeId")).isEqualTo("orders*");
        assertThat(integration.lastAction().getString("exchanges")).isEqualTo("false");
    }

    @Test
    void theStructureAndTheTopProcessorsAndTheTopology() throws Exception {
        answers.put("route-structure", Map.of("routes", List.of()));
        answers.put("top-processors", Map.of("processors", List.of()));
        answers.put("route-topology", Map.of("nodes", List.of()));

        call("get_route_structure", Map.of());
        assertThat(integration.lastAction().getString("filter")).isEqualTo("*");
        call("get_top_processors", Map.of());
        assertThat(integration.lastAction().getString("action")).isEqualTo("top-processors");
        call("get_route_topology", Map.of());
        assertThat(integration.lastAction().getString("metric")).isEqualTo("true");
        assertThat(integration.lastAction().getString("external")).isEqualTo("true");
        call("get_route_topology", Map.of("metric", "false", "external", "false"));
        assertThat(integration.lastAction().getString("metric")).isEqualTo("false");
    }

    @Test
    void theTracing() throws Exception {
        answers.put("trace", Map.of("enabled", true));

        call("trace_control", Map.of("action", "enable"));
        assertThat(integration.lastAction().getString("enabled")).isEqualTo("true");
        call("trace_control", Map.of("action", "DISABLE"));
        assertThat(integration.lastAction().getString("enabled")).isEqualTo("false");
        call("trace_control", Map.of("action", "dump"));
        assertThat(integration.lastAction().getString("dump")).isEqualTo("true");

        assertThatThrownBy(() -> call("trace_control", Map.of("action", "start")))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessage("Unknown trace action: start. Use 'enable', 'disable', or 'dump'.");
        assertThatThrownBy(() -> call("trace_control", Map.of()))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessage("action is required (enable, disable, dump)");
    }

    @Test
    void browsingAnEndpoint() throws Exception {
        answers.put("browse", Map.of("browse", List.of()));

        call("browse_endpoint", Map.of("endpoint", "seda:orders"));
        assertThat(integration.lastAction().getString("filter")).isEqualTo("seda:orders");
        assertThat(integration.lastAction().getInteger("limit")).isEqualTo(50);
        call("browse_endpoint", Map.of("endpoint", "seda:orders", "limit", "5"));
        assertThat(integration.lastAction().getInteger("limit")).isEqualTo(5);

        assertThatThrownBy(() -> call("browse_endpoint", Map.of()))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessage("endpoint is required");
    }

    @Test
    void theRouteReadsPassTheLimitOfRoutesToTheConsole() throws Exception {
        answers.put("source", Map.of("routes", List.of()));
        answers.put("route-dump", Map.of("routes", List.of()));
        answers.put("route-structure", Map.of("routes", List.of()));

        for (String tool : List.of("get_route_source", "get_route_dump", "get_route_structure")) {
            // no limit: the console is not bounded, as before
            call(tool, Map.of());
            assertThat(integration.lastAction().containsKey("limit")).as(tool).isFalse();
            call(tool, Map.of("limit", "3"));
            assertThat(integration.lastAction().getInteger("limit")).as(tool).isEqualTo(3);
            // the one limit rule: below 1 is no limit
            call(tool, Map.of("limit", "0"));
            assertThat(integration.lastAction().containsKey("limit")).as(tool).isFalse();
            assertThatThrownBy(() -> call(tool, Map.of("limit", "many")))
                    .isInstanceOf(ToolExecutionException.class)
                    .hasMessage("limit must be a whole number, got: many");
        }
    }

    @Test
    void browsingAnEndpointCanBoundTheBody() throws Exception {
        answers.put("browse", Map.of("browse", List.of()));

        call("browse_endpoint", Map.of("endpoint", "seda:orders"));
        assertThat(integration.lastAction().containsKey("bodyMaxChars")).isFalse();
        call("browse_endpoint", Map.of("endpoint", "seda:orders", "bodyMaxChars", "200"));
        assertThat(integration.lastAction().getInteger("bodyMaxChars")).isEqualTo(200);
        assertThatThrownBy(() -> call("browse_endpoint", Map.of("endpoint", "seda:orders", "bodyMaxChars", "big")))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessage("bodyMaxChars must be a whole number, got: big");
    }

    @Test
    void theSourceOfTheRoutesIsCappedByDefaultAndTheCapIsSaid() throws Exception {
        // two routes of one file: each answer repeats the whole file, 15 lines of 1000 characters
        List<Object> routes = List.of(sourceRoute("a", 15), sourceRoute("b", 15));
        answers.put("source", Map.of("routes", routes));

        // the default cap is 20000 characters: route a in full, route b cut after the 5 lines that fit
        JsonObject capped = (JsonObject) Jsoner.deserialize(call("get_route_source", Map.of()).toString());
        assertThat(codeLines(routeAt(capped, 0))).isEqualTo(15);
        assertThat(routeAt(capped, 0).containsKey("codeTruncated")).isFalse();
        assertThat(codeLines(routeAt(capped, 1))).isEqualTo(5);
        assertThat(routeAt(capped, 1).getBoolean("codeTruncated")).isTrue();
        assertThat(capped.getString("note")).contains("maxChars");

        // a bigger cap gives everything, and no note
        JsonObject all = (JsonObject) Jsoner.deserialize(
                call("get_route_source", Map.of("maxChars", "100000")).toString());
        assertThat(codeLines(routeAt(all, 1))).isEqualTo(15);
        assertThat(all.containsKey("note")).isFalse();

        // a smaller cap cuts the first route, and a later one keeps its id but no code
        JsonObject small = (JsonObject) Jsoner.deserialize(
                call("get_route_source", Map.of("maxChars", "3000")).toString());
        assertThat(codeLines(routeAt(small, 0))).isEqualTo(3);
        assertThat(routeAt(small, 1).getString("routeId")).isEqualTo("b");
        assertThat(routeAt(small, 1).containsKey("code")).isFalse();
        assertThat(routeAt(small, 1).getBoolean("codeTruncated")).isTrue();

        // the one limit rule: below 1 is the default cap, not a number fails
        JsonObject zero = (JsonObject) Jsoner.deserialize(
                call("get_route_source", Map.of("maxChars", "0")).toString());
        assertThat(codeLines(routeAt(zero, 1))).isEqualTo(5);
        assertThatThrownBy(() -> call("get_route_source", Map.of("maxChars", "lots")))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessage("maxChars must be a whole number, got: lots");
    }

    private static JsonObject sourceRoute(String id, int lines) {
        JsonObject route = new JsonObject();
        route.put("routeId", id);
        route.put("from", "timer:" + id);
        JsonArray code = new JsonArray();
        for (int i = 1; i <= lines; i++) {
            JsonObject line = new JsonObject();
            line.put("line", i);
            line.put("code", "x".repeat(1000));
            code.add(line);
        }
        route.put("code", code);
        return route;
    }

    private static JsonObject routeAt(JsonObject answer, int index) {
        return (JsonObject) ((JsonArray) answer.get("routes")).get(index);
    }

    private static int codeLines(JsonObject route) {
        return ((JsonArray) route.get("code")).size();
    }

    @Test
    void thePropertiesTheEndpointsAndTheServicesCanBeFilteredAndLimited() throws Exception {
        JsonObject status = new JsonObject();
        status.put("properties", Map.of("locations", List.of("app.properties"), "properties", List.of(
                Map.of("key", "camel.component.kafka.brokers", "value", "localhost:9092"),
                Map.of("key", "orders.topic", "value", "Kafka-orders"),
                Map.of("key", "greeting", "value", "hello"))));
        status.put("endpoints", Map.of("size", 2, "endpoints", List.of(
                Map.of("uri", "kafka://orders", "routeId", "in"),
                Map.of("uri", "file://out", "routeId", "kafka-archive"))));
        status.put("services", Map.of("services", List.of(
                Map.of("component", "kafka", "endpointUri", "kafka://orders"),
                Map.of("component", "sql", "endpointUri", "sql://x", "serviceUrl", "jdbc:h2:mem"))));
        writeStatus(status);

        // the key and the value, in any case: a model searches for what it sees in the code
        JsonObject kafka = json("get_properties", Map.of("filter", "kafka"));
        assertThat(values(kafka, "properties", "key")).containsExactly("camel.component.kafka.brokers", "orders.topic");
        assertThat(kafka.containsKey("locations")).isTrue();
        assertThat(kafka.containsKey("note")).isFalse();
        assertThat(values(json("get_properties", Map.of("filter", "orders.*")), "properties", "key"))
                .containsExactly("orders.topic");
        assertThat(values(json("get_endpoints", Map.of("filter", "kafka")), "endpoints", "uri"))
                .containsExactly("kafka://orders", "file://out");
        assertThat(values(json("get_services", Map.of("filter", "jdbc")), "services", "component"))
                .containsExactly("sql");

        // what the limit leaves out is said, with how many match
        JsonObject first = json("get_properties", Map.of("filter", "kafka", "limit", "1"));
        assertThat(values(first, "properties", "key")).containsExactly("camel.component.kafka.brokers");
        assertThat(first.getString("note")).contains("first 1 of 2 properties that match the filter");
        JsonObject both = json("get_endpoints", Map.of("limit", "2"));
        assertThat(values(both, "endpoints", "uri")).hasSize(2);
        assertThat(both.containsKey("note")).isFalse();
    }

    @Test
    void aFilterWrittenAsInTheRouteOrWithAWildcardAtEitherEndFindsTheEndpoint() throws Exception {
        writeStatus(new JsonObject(
                Map.of("endpoints", Map.of("endpoints", List.of(
                        Map.of("uri", "kafka://orders?groupId=shop"), Map.of("uri", "direct://my-kafka"))))));

        // the integration has kafka://orders where the route has kafka:orders
        for (String filter : List.of("kafka:orders", "kafka://orders", "kafka:*", "KAFKA*", "*orders*", "*=shop")) {
            assertThat(values(json("get_endpoints", Map.of("filter", filter)), "endpoints", "uri")).as(filter)
                    .containsExactly("kafka://orders?groupId=shop");
        }
        assertThat(values(json("get_endpoints", Map.of("filter", "*kafka*")), "endpoints", "uri")).hasSize(2);
    }

    @Test
    void aServiceIsFoundByEachOfItsKeys() throws Exception {
        writeStatus(new JsonObject(
                Map.of("services", Map.of("services", List.of(
                        Map.of("component", "alpha", "endpointUri", "bravo", "serviceUrl", "charlie", "routeId", "delta"),
                        Map.of("component", "other", "endpointUri", "other", "protocol", "echo"))))));

        for (String filter : List.of("alpha", "bravo", "charlie", "delta")) {
            assertThat(values(json("get_services", Map.of("filter", filter)), "services", "component")).as(filter)
                    .containsExactly("alpha");
        }
    }

    @Test
    void aBoundOnNothingAddsNoNote() throws Exception {
        Map<String, String> bounds = Map.of("filter", "kafka", "limit", "1");

        // no status of the integration: a text
        assertThat(call("get_properties", bounds).toString()).startsWith("No status available");
        // the console leaves the list out when there are no properties
        writeStatus(new JsonObject(
                Map.of("properties", Map.of("locations", List.of()), "endpoints", Map.of("endpoints", List.of()))));
        assertThat(call("get_properties", bounds)).isEqualTo("{\"locations\":[]}");
        assertThat(call("get_endpoints", bounds)).isEqualTo("{\"endpoints\":[]}");
    }

    @Test
    void aBodyThatIsDataIsCutInItsTextAndItsJson() throws Exception {
        // a Map or a list is traced as text and as JSON
        Map<String, Object> big = Map.of("type", "java.util.LinkedHashMap", "value", "{sku=" + "x".repeat(50) + "}",
                "json", Map.of("sku", "x".repeat(50)), "jsonTypes", Map.of("/price", "java.math.BigDecimal"));
        // data of the user with the names the tracer uses: it is small enough, so it is not touched
        Map<String, Object> small = Map.of("type", "java.util.LinkedHashMap", "value", "{..}",
                "json", Map.of("responseBody", "x".repeat(25)));
        answers.put("trace", Map.of("enabled", true, "traces", List.of(
                Map.of("uid", 1, "message", Map.of("body", small)),
                Map.of("uid", 2, "message", Map.of("body", small)),
                Map.of("uid", 3, "message", Map.of("body", big),
                        "calls", List.of(Map.of("request", Map.of("body", big)))))));

        // both bounds together
        JsonObject cut = json("trace_control", Map.of("action", "dump", "limit", "2", "bodyMaxChars", "45"));

        assertThat(values(cut, "traces", "uid")).containsExactly("2", "3");
        assertThat(cut.toJson()).contains("\"json\":{\"responseBody\":\"" + "x".repeat(25) + "\"}")
                .doesNotContain("\"sku\"").doesNotContain("jsonTypes").doesNotContain("x".repeat(41));
        assertThat(cut.toJson().split("Body clipped after 45 chars", -1)).hasSize(3);

        // they are for the dump only
        String status = call("trace_control", Map.of("action", "enable", "limit", "1")).toString();
        assertThat(status).contains("\"uid\":1").doesNotContain("note");
    }

    @Test
    void theSecretsTheClientMasksAreMaskedBeforeABodyIsCutOrSearched() throws Exception {
        ToolContext ctx = new ToolContext();
        ctx.selectProcess(PID);
        // a mask that needs the whole secret, as the one of the MCP server does for XML and JSON
        ctx.setSecretMask(text -> text.replace("<pin>12345678</pin>", "<pin>***</pin>"));
        answers.put("trace", Map.of("traces", List.of(
                Map.of("message", Map.of("body", Map.of("value", "<pin>12345678</pin>" + "x".repeat(50)))))));
        writeStatus(new JsonObject(
                Map.of("endpoints", Map.of("endpoints", List.of(Map.of("uri", "a:b?x=<pin>12345678</pin>"))))));

        String cut = ToolRegistry.execute("trace_control", ctx, Map.of("action", "dump", "bodyMaxChars", "10")).toString();
        assertThat(cut).contains("Body clipped after 10 chars").doesNotContain("123");
        String found = ToolRegistry.execute("get_endpoints", ctx, Map.of("filter", "1234")).toString();
        assertThat(found).contains("None of the 1 endpoints");
    }

    @Test
    void aFilterThatMatchesNothingSaysWhatToDo() throws Exception {
        writeStatus(new JsonObject(
                Map.of("endpoints", Map.of("endpoints", List.of(Map.of("uri", "direct://a"), Map.of("uri", "log://b"))))));

        JsonObject none = json("get_endpoints", Map.of("filter", "kafka"));
        assertThat(values(none, "endpoints", "uri")).isEmpty();
        assertThat(none.getString("note")).contains("None of the 2 endpoints has 'kafka' in uri or routeId")
                .contains("leave out filter");
    }

    @Test
    void withoutABoundTheListsAreAsTheIntegrationWroteThem() throws Exception {
        JsonObject endpoints = new JsonObject(Map.of("endpoints", List.of(Map.of("uri", "direct://a"))));
        writeStatus(new JsonObject(Map.of("endpoints", endpoints)));

        assertThat(call("get_endpoints", Map.of())).isEqualTo(endpoints.toJson());
        // the one limit rule: below 1 is no limit, not a number fails
        assertThat(call("get_endpoints", Map.of("limit", "0", "filter", " "))).isEqualTo(endpoints.toJson());
        assertThatThrownBy(() -> call("get_endpoints", Map.of("limit", "many")))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessage("limit must be a whole number, got: many");
    }

    @Test
    void theTraceDumpKeepsTheLatestStepsAndCutsTheirBodies() throws Exception {
        String body = "x".repeat(50);
        Map<String, Object> message = Map.of("body", Map.of("type", "java.lang.String", "value", body));
        // the calls of a step have bodies of their own
        Map<String, Object> call = Map.of("request", message, "answer", message,
                "exception", Map.of("cause", Map.of("responseBody", body)));
        answers.put("trace", Map.of("enabled", true, "traces", List.of(
                Map.of("uid", 1, "message", message),
                Map.of("uid", 2, "message", message),
                Map.of("uid", 3, "message", message, "calls", List.of(call)))));

        // the traces are oldest first: the limit keeps the last ones
        JsonObject latest = json("trace_control", Map.of("action", "dump", "limit", "2"));
        assertThat(values(latest, "traces", "uid")).containsExactly("2", "3");
        assertThat(latest.getString("note")).contains("latest 2 of 3 traced steps");
        assertThat(latest.toJson()).contains(body);

        JsonObject cut = json("trace_control", Map.of("action", "dump", "bodyMaxChars", "10"));
        assertThat(values(cut, "traces", "uid")).containsExactly("1", "2", "3");
        assertThat(cut.containsKey("note")).isFalse();
        assertThat(cut.toJson()).doesNotContain("x".repeat(11));
        // three messages, and the request, the answer and the response of the failed call
        assertThat(cut.toJson().split("Body clipped after 10 chars", -1)).hasSize(7);
    }

    @Test
    void theThreadDumpByNameAndWithoutTheStackTraces() throws Exception {
        answers.put("thread-dump", Map.of("threadCount", 3, "threads", List.of(
                Map.of("id", 1, "name", "main", "stackTrace", List.of("a.B.c")),
                Map.of("id", 2, "name", "Camel (app) thread #1", "stackTrace", List.of("a.B.c")),
                Map.of("id", 3, "name", "Camel (app) thread #2", "stackTrace", List.of("a.B.c")))));

        JsonObject camel = json("get_thread_dump", Map.of("filter", "camel"));
        assertThat(values(camel, "threads", "id")).containsExactly("2", "3");
        assertThat(camel.toJson()).contains("a.B.c");
        assertThat(camel.getInteger("threadCount")).isEqualTo(3);

        JsonObject names = json("get_thread_dump", Map.of("stackTrace", "false", "limit", "1"));
        assertThat(values(names, "threads", "name")).containsExactly("main");
        assertThat(names.toJson()).doesNotContain("stackTrace");
        assertThat(names.getString("note")).contains("first 1 of 3 threads");
    }

    private JsonObject json(String tool, Map<String, String> args) throws Exception {
        return (JsonObject) Jsoner.deserialize(call(tool, args).toString());
    }

    private static List<String> values(JsonObject answer, String list, String key) {
        return ((JsonArray) answer.get(list)).stream().map(entry -> String.valueOf(((JsonObject) entry).get(key))).toList();
    }

    @Test
    void theGenAiCallsComeFromTheGenAiAction() throws Exception {
        answers.put("genai", Map.of("level", "full", "calls", List.of()));

        call("get_genai", Map.of());
        assertThat(integration.lastAction().getString("action")).isEqualTo("genai");
        assertThat(integration.lastAction()).doesNotContainKeys("limit", "id", "content");
        call("get_genai", Map.of("limit", "50", "content", "true"));
        assertThat(integration.lastAction()).containsEntry("limit", "50").containsEntry("content", "true");
        call("get_genai", Map.of("id", "7", "limit", " "));
        assertThat(integration.lastAction()).containsEntry("id", "7").doesNotContainKey("limit");
    }

    @Test
    void theSpansAndTheStartupStepsAndTheThreads() throws Exception {
        answers.put("span", Map.of("spans", List.of()));
        answers.put("startup-recorder", Map.of("steps", List.of()));
        answers.put("thread-dump", Map.of("threads", List.of()));
        answers.put("heap-histogram", Map.of("classes", List.of()));

        call("get_spans", Map.of());
        assertThat(integration.lastAction().getString("limit")).isEqualTo("100");
        call("get_spans", Map.of("limit", "7"));
        assertThat(integration.lastAction().getString("limit")).isEqualTo("7");
        call("get_startup_steps", Map.of());
        assertThat(integration.lastAction().getString("action")).isEqualTo("startup-recorder");
        call("get_thread_dump", Map.of());
        assertThat(integration.lastAction().getString("action")).isEqualTo("thread-dump");
        call("get_heap_histogram", Map.of());
        assertThat(integration.lastAction().getString("action")).isEqualTo("heap-histogram");
    }

    @Test
    void aHeapDumpWithANameAndOnlyTheLiveObjects() throws Exception {
        answers.put("heap-dump", Map.of("file", "/tmp/orders.hprof"));

        call("write_heap_dump", Map.of());
        assertThat(integration.lastAction().containsKey("name")).isFalse();
        assertThat(integration.lastAction().containsKey("live")).isFalse();

        call("write_heap_dump", Map.of("name", "orders", "live", "false"));
        assertThat(integration.lastAction().getString("name")).isEqualTo("orders");
        assertThat(integration.lastAction().getString("live")).isEqualTo("false");
    }

    @Test
    void aMessageWithHeaders() throws Exception {
        answers.put("send", Map.of("status", "success", "elapsed", 5));

        Object answer = call("send_message", Map.of("endpoint", "direct:orders", "body", "hello",
                "headers", "id=1\norigin = web\n"));

        assertThat(answer.toString()).contains("\"status\":\"success\"");
        JsonObject action = integration.lastAction();
        assertThat(action.getString("endpoint")).isEqualTo("direct:orders");
        assertThat(action.getString("body")).isEqualTo("hello");
        // as the send action of the CLI connector reads them: a key and a value for each header
        List<JsonObject> headers = action.getCollection("headers");
        assertThat(headers).hasSize(2);
        assertThat(headers.get(0)).containsEntry("key", "id").containsEntry("value", "1");
        assertThat(headers.get(1)).containsEntry("key", "origin").containsEntry("value", "web");
    }

    @Test
    void aHeaderThatIsNotAKeyAndAValueIsAnError() {
        answers.put("send", Map.of("status", "success"));

        assertThatThrownBy(() -> call("send_message", Map.of("endpoint", "direct:orders", "headers", "id")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A line of headers must be in key=value format, was: id (or pass a JSON object)");
    }

    @Test
    void anIntervalThatIsNotATimeOrARangeIsAToolError() {
        answers.put("send", Map.of("status", "success"));

        assertThatThrownBy(() -> call("send_message", Map.of("endpoint", "direct:orders", "repeat", "5",
                "interval", "500..100")))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessageContaining("from the shortest to the longest");
        assertThat(integration.lastAction()).isNull();
    }

    @Test
    void aSqlQuery() throws Exception {
        answers.put("sql-query", Map.of("columns", List.of("id"), "rows", List.of()));

        call("execute_sql", Map.of("query", "select id from orders"));
        JsonObject action = integration.lastAction();
        assertThat(action.getString("sql")).isEqualTo("select id from orders");
        assertThat(action.getInteger("maxRows")).isEqualTo(100);
        assertThat(action.getInteger("queryTimeout")).isEqualTo(30);
        assertThat(action.containsKey("datasource")).isFalse();

        call("execute_sql", Map.of("query", "select 1", "datasource", "ordersDS", "maxRows", "5"));
        assertThat(integration.lastAction().getString("datasource")).isEqualTo("ordersDS");
        assertThat(integration.lastAction().getInteger("maxRows")).isEqualTo(5);
    }

    @Test
    void controllingARoute() throws Exception {
        answers.put("route", Map.of("status", "success"));

        assertThat(call("stop_route", Map.of("routeId", "orders"))).isEqualTo("Route orders: stop done");
        assertThat(integration.lastAction().getString("id")).isEqualTo("orders");
        assertThat(integration.lastAction().getString("command")).isEqualTo("stop");

        answers.put("route", Map.of("status", "failed", "error", "No route with id: payments"));
        assertThatThrownBy(() -> call("start_route", Map.of("routeId", "payments")))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessageContaining("No route with id: payments");
    }

    @Test
    void theCircuitBreakersOfEachKind() throws Exception {
        JsonObject resilience = new JsonObject(
                Map.of("routeId", "orders", "id", "cb1", "state", "OPEN",
                        "bufferedCalls", 10, "successfulCalls", 4, "failedCalls", 6, "notPermittedCalls", 2,
                        "failureRate", 60.0, "fallbackCalls", 8, "timedOutCalls", 1));
        JsonObject tolerance = new JsonObject(
                Map.of("routeId", "payments", "id", "cb2", "state", "CLOSED",
                        "successfulCalls", 3, "bulkheadRejectedCalls", 5));
        JsonObject core = new JsonObject(Map.of("routeId", "audit", "state", "HALF_OPEN"));
        JsonObject status = new JsonObject();
        status.put("context", new JsonObject(Map.of("name", "myApp")));
        status.put("resilience4j", new JsonObject(Map.of("circuitBreakers", new JsonArray(List.of(resilience)))));
        status.put("fault-tolerance", new JsonObject(Map.of("circuitBreakers", new JsonArray(List.of(tolerance)))));
        status.put("circuit-breaker", new JsonObject(Map.of("circuitBreakers", new JsonArray(List.of(core)))));
        writeStatus(status);

        JsonObject answer = (JsonObject) Jsoner.deserialize(call("get_circuit_breakers", Map.of()).toString());

        assertThat(answer.getInteger("count")).isEqualTo(3);
        List<JsonObject> breakers = answer.getCollection("circuitBreakers");
        assertThat(breakers.get(0)).containsEntry("component", "resilience4j").containsEntry("state", "OPEN");
        // the calls of the fallback, the timeouts and the full bulkhead, as camel get circuit-breaker shows them
        assertThat(breakers.get(0).getInteger("fallbackCalls")).isEqualTo(8);
        assertThat(breakers.get(0).getInteger("timedOutCalls")).isEqualTo(1);
        assertThat(breakers.get(1)).containsEntry("component", "fault-tolerance");
        assertThat(breakers.get(1).getInteger("bulkheadRejectedCalls")).isEqualTo(5);
        assertThat(breakers.get(2)).containsEntry("component", "core").containsEntry("state", "HALF_OPEN");
        assertThat(answer.containsKey("hint")).isFalse();
    }

    @Test
    void noCircuitBreakers() throws Exception {
        writeStatus(new JsonObject(Map.of("context", new JsonObject(Map.of("name", "myApp")))));

        JsonObject answer = (JsonObject) Jsoner.deserialize(call("get_circuit_breakers", Map.of()).toString());

        assertThat(answer.getInteger("count")).isZero();
        assertThat(answer.getString("hint")).startsWith("No circuit breakers found.");
    }

    @Test
    void theSectionsOfTheStatus() throws Exception {
        JsonObject status = new JsonObject();
        status.put("micrometer", new JsonObject(Map.of("counters", new JsonArray())));
        status.put("dataSources", new JsonObject(Map.of("dataSources", new JsonArray())));
        writeStatus(status);

        assertThat(call("get_metrics", Map.of())).isEqualTo("{\"counters\":[]}");
        assertThat(call("get_datasources", Map.of())).isEqualTo("{\"dataSources\":[]}");
    }

    @Test
    void theErrorsAndTheHistory() throws Exception {
        assertThat(call("camel_get_errors", Map.of())).isEqualTo("No errors captured.");
        assertThat(call("get_history", Map.of())).isEqualTo("No message history available.");

        Files.writeString(CommandLineHelper.getCamelDir().resolve(PID + "-error.json"), "{\"errors\":[]}");
        assertThat(call("camel_get_errors", Map.of())).isEqualTo("{\"errors\":[]}");
    }

    private static Object call(String tool, Map<String, String> args) {
        ToolContext ctx = new ToolContext();
        ctx.selectProcess(PID);
        return ToolRegistry.execute(tool, ctx, new HashMap<>(args));
    }

    private static void writeStatus(JsonObject status) throws Exception {
        Files.writeString(CommandLineHelper.getCamelDir().resolve(PID + "-status.json"), status.toJson());
    }
}
