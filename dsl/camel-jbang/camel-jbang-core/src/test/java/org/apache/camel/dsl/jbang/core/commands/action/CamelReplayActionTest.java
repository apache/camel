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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-28994: camel cmd replay sends the recorded messages again, and compares the answers.
 */
@ExtendWith(MockitoExtension.class)
class CamelReplayActionTest extends ActionCommandTestSupport {

    @TempDir
    Path dir;

    // the messages the integration got
    private final List<JsonObject> sent = new ArrayList<>();
    // what the integration tells about the recorded calls
    private final JsonObject played = new JsonObject();
    private JsonObject structure = ExternalCallsTest.structure(
            ExternalCallsTest.route("orders", "direct:orders", ExternalCallsTest.to("log:x")));

    @BeforeEach
    void theIntegration() throws Exception {
        JsonObject status = ExternalCallsTest.status(Map.of(), Map.of());
        status.put("context", new JsonObject(Map.of("name", "shop")));
        writeStatusFile(TEST_PID, status);
    }

    private int replay(Map<String, String> answers, String... args) throws Exception {
        CamelReplayAction command = new CamelJBangMain().withPrinter(printer).command(new CamelReplayAction());
        CommandLineTestHelper.parse(command, args);
        return callWithResponses(command, action -> {
            if ("route-structure".equals(action.getString("action"))) {
                return structure;
            }
            sent.add(action);
            if ("replay-calls".equals(action.getString("action"))) {
                return new JsonObject(Map.of("calls", played));
            }
            String name = Path.of(action.getString("body").substring(5)).getFileName().toString();
            JsonObject answer = answer(answers.get(name));
            if (!played.isEmpty() && action.get("calls") instanceof JsonArray calls && !calls.isEmpty()) {
                answer.put("calls", played);
            }
            return answer;
        });
    }

    /** The answer of the integration with a body, or with the exception after a !, or a timeout for null. */
    private static JsonObject answer(String body) {
        JsonObject jo = new JsonObject();
        jo.put("endpoint", "direct://orders");
        if (body == null) {
            jo.put("status", "timeout");
        } else if (body.startsWith("!")) {
            jo.put("status", "error");
            jo.put("exception", new JsonObject(Map.of("type", "a.B", "message", body.substring(1))));
        } else {
            jo.put("status", "success");
            jo.put("message", TraceRecorderTest.trace(false, "orders", "E9", body, Map.of()).getMap("message"));
        }
        return jo;
    }

    private void record(int number, String message, String reply) throws Exception {
        TraceRecorder.write(dir, number, new TraceRecorder.Message("E" + number, message, Map.of("country", "DK"), null));
        if (reply != null) {
            TraceRecorder.writeReply(dir, number, reply.startsWith("!")
                    ? new TraceRecorder.Reply(null, Map.of(), "a.B", reply.substring(1), null)
                    : new TraceRecorder.Reply(reply, Map.of(), null, null, null));
        }
    }

    @Test
    void theSameAnswers() throws Exception {
        record(1, "{\"id\": 1}", "{\"total\": 5, \"at\": 1}");
        record(2, "{\"id\": 2}", "!No quantity");

        int exit = replay(Map.of("001.json", "{\"at\": 2, \"total\": 5}", "002.json", "!No quantity"),
                "shop", "--endpoint=orders", "--from=" + dir, "--ignore=/at", "--timeout=5s");

        assertThat(exit).isEqualTo(CliExitCode.OK);
        assertThat(printer.getStdout().lines().map(String::stripTrailing))
                .containsExactly("001  same", "002  same", "2 of 2 the same");
        // the answers of the recording are not messages to send
        assertThat(sent).hasSize(2);
        JsonObject first = sent.get(0);
        assertThat(first.getString("endpoint")).isEqualTo("orders");
        assertThat(first.getString("exchangePattern")).isEqualTo("InOut");
        assertThat(first.getLong("pollTimeout")).isEqualTo(5000);
        assertThat(first.getString("body")).isEqualTo("file:" + dir.resolve("001.json").toAbsolutePath());
        assertThat(first.getCollection("headers").toString()).contains("country").contains("DK");
    }

    /** Through direct, seda or a stub, the route gets what the real component gave (CAMEL-29020). */
    @Test
    void whatTheSourceGaveIsGivenBack() throws Exception {
        record(1, "{\"ID\": 1}", "ok");
        TraceRecorder.writeSource(dir, 1, new TraceRecorder.Source(
                new JsonObject(Map.of("CamelFileLength", 42)),
                new JsonObject(
                        Map.of("body", "Map", "header/CamelFileLength", "java.lang.Long", "header/CamelKafkaManualCommit",
                                "org.foo.Commit"))));

        int exit = replay(Map.of("001.json", "no"), "shop", "--endpoint=orders", "--from=" + dir);

        assertThat(exit).isEqualTo(CliExitCode.FAILURE);
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).getCollection("headers").toString()).contains("country", "CamelFileLength", "42");
        assertThat(sent.get(0).<JsonObject> getMap("types")).containsEntry("body", "Map");
        assertThat(printer.getStdout())
                .contains("not given to the route as it was recorded: header CamelKafkaManualCommit (org.foo.Commit)");

        // a snapshot counts as that version
        for (String version : List.of("4.25.0", "4.25.0-SNAPSHOT", "4.26.0")) {
            withVersion(version);
            replay(Map.of("001.json", "ok"), "shop", "--endpoint=orders", "--from=" + dir);
            assertThat(sent.get(sent.size() - 1).get("types")).as(version).isNotNull();
        }

        // an older integration has no way to make them
        sent.clear();
        withVersion("4.24.0");
        replay(Map.of("001.json", "ok"), "shop", "--endpoint=orders", "--from=" + dir);
        assertThat(sent.get(0).get("types")).isNull();
        assertThat(sent.get(0).getCollection("headers").toString()).doesNotContain("CamelFileLength");
    }

    private void recordCalls(int number) throws Exception {
        RecordedCalls.write(dir, number, RecordedCalls.of(new JsonArray(
                List.of(RecordedCallsTest.traced("sql:lookup", "7", "{\"type\": \"java.lang.String\", \"value\": \"Ann\"}"))),
                RecordedCallsTest.entered(), false));
    }

    /** The stubs answer what the real systems did, after the same time (CAMEL-29022). */
    @Test
    void theCallsToExternalSystems() throws Exception {
        record(1, "7", "ok");
        recordCalls(1);

        assertThat(replay(Map.of("001.txt", "ok"), "shop", "--endpoint=orders", "--from=" + dir)).isEqualTo(CliExitCode.OK);

        assertThat((JsonArray) sent.get(0).get("calls")).hasSize(1);
        assertThat(sent.get(0).getDouble("callsDelay")).isEqualTo(1);
        // the time of the call comes on top
        assertThat(sent.get(0).getLong("pollTimeout")).isEqualTo(20038);

        replay(Map.of("001.txt", "ok"), "shop", "--endpoint=orders", "--from=" + dir, "--delay=none");
        assertThat(sent.get(1).getDouble("callsDelay")).isZero();
        assertThat(sent.get(1).getLong("pollTimeout")).isEqualTo(20000);

        replay(Map.of("001.txt", "ok"), "shop", "--endpoint=orders", "--from=" + dir, "--delay=2.5");
        assertThat(sent.get(2).getDouble("callsDelay")).isEqualTo(2.5);
        assertThat(sent.get(2).getLong("pollTimeout")).isEqualTo(20095);

        for (String delay : List.of("-1", "slow", "1e9")) {
            assertThatThrownBy(
                    () -> replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir, "--delay=" + delay))
                    .as(delay).isInstanceOf(CliException.class).hasMessageContaining("--delay must be");
        }
    }

    /** What the route sends to external systems is compared as well (CAMEL-29029). */
    @Test
    void theRouteSendsSomethingElse() throws Exception {
        record(1, "7", "ok");
        recordCalls(1);
        played.put("changed", new JsonArray(
                List.of(Jsoner.deserialize("{\"call\": 0, \"body\": {\"type\": \"java.lang.String\", \"value\": \"8\"}}"))));

        assertThat(replay(Map.of("001.txt", "ok"), "shop", "--endpoint=orders", "--from=" + dir))
                .isEqualTo(CliExitCode.FAILURE);
        assertThat(printer.getStdout().lines()).containsExactly("001  different", "     sent to sql:lookup: body",
                "       recorded  7", "       now       8", "0 of 1 the same");

        assertThat(replay(Map.of("001.txt", "ok"), "shop", "--endpoint=orders", "--from=" + dir, "--ignore=calls"))
                .isEqualTo(CliExitCode.OK);
    }

    @Test
    void theRouteMakesOtherCalls() throws Exception {
        record(1, "7", "ok");
        recordCalls(1);
        record(2, "8", "ok");
        played.put("notCalled", new JsonArray(List.of(0)));
        played.put("notRecorded", new JsonArray(List.of(new JsonObject(Map.of("endpoint", "sql:other")))));
        played.put("notRestored", new JsonArray(List.of("the exception of sql:lookup (a.B)")));

        assertThat(replay(Map.of("001.txt", "ok", "002.txt", "ok"), "shop", "--endpoint=orders", "--from=" + dir, "--json"))
                .isEqualTo(CliExitCode.FAILURE);

        JsonObject first = (JsonObject) ((JsonArray) ((JsonObject) Jsoner.deserialize(printer.getStdout())).get("results"))
                .get(0);
        assertThat(first.getString("status")).isEqualTo("different");
        assertThat(first.get("calls")).isEqualTo(new JsonArray(
                List.of(
                        new JsonObject(Map.of("endpoint", "sql:other", "change", "new")),
                        new JsonObject(Map.of("endpoint", "sql:lookup", "change", "gone")))));
        assertThat(first.get("notRestored").toString()).contains("the exception of sql:lookup");
        assertThat((JsonArray) sent.get(0).get("callsGone")).isEmpty();
        // no need to wait for it again
        assertThat(sent.get(1).get("callsGone")).isEqualTo(new JsonArray(List.of("sql:lookup")));
        assertThat((JsonArray) sent.get(1).get("calls")).isEmpty();
    }

    private void withVersion(String version) throws Exception {
        JsonObject status = ExternalCallsTest.status(Map.of(), Map.of());
        status.put("context", new JsonObject(Map.of("name", "shop", "version", version)));
        writeStatusFile(TEST_PID, status);
    }

    @Test
    void otherAnswers() throws Exception {
        record(1, "{\"id\": 1}", "{\"total\": 120.50}");
        record(2, "{\"id\": 2}", null);
        record(3, "{\"id\": 3}", "x".repeat(100));
        record(4, "{\"id\": 4}", "ok");

        int exit = replay(Map.of("001.json", "{\"total\": 99.00}", "003.json", "y"),
                "shop", "--endpoint=direct:orders", "--from=" + dir);

        assertThat(exit).isEqualTo(CliExitCode.FAILURE);
        assertThat(printer.getStdout().lines()).containsExactly(
                "001  different",
                "     body /total",
                "       recorded  120.50",
                "       now       99.00",
                "002  skipped (no answer was recorded)",
                "003  different",
                "     body",
                "       recorded  " + "x".repeat(60) + "...",
                "       now       y",
                "004  different (no answer within 20000 millis)",
                "0 of 3 the same (1 skipped)");
    }

    @Test
    void theOutcomeAsJson() throws Exception {
        record(1, "{\"id\": 1}", "{\"total\": 1}");

        int exit = replay(Map.of("001.json", "{\"total\": 2}"), "shop", "--endpoint=orders", "--from=" + dir, "--json");

        assertThat(exit).isEqualTo(CliExitCode.FAILURE);
        assertThat(Jsoner.deserialize(printer.getStdout(), (JsonObject) null).toJson()).isEqualTo(
                "{\"route\":\"orders\",\"messages\":1,\"same\":0,\"different\":1,\"skipped\":0,\"results\":[{\"message\":\"001\","
                                                                                                  + "\"status\":\"different\",\"differences\":[{\"where\":\"body \\/total\",\"recorded\":\"1\",\"now\":\"2\"}]}]}");
    }

    @Test
    void refusesToCallExternalSystems() throws Exception {
        structure = ExternalCallsTest.structure(ExternalCallsTest.route("orders", "direct:orders",
                ExternalCallsTest.to("sql:insert into orders"), ExternalCallsTest.to("smtp:mail")));
        record(1, "{\"id\": 1}", "ok");

        assertThatThrownBy(() -> replay(Map.of("001.json", "ok"), "shop", "--endpoint=orders", "--from=" + dir))
                .isInstanceOfSatisfying(CliException.class, e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.USAGE))
                .hasMessage("""
                        Route orders calls systems that are not stubbed, and a replay would call them for real:
                          sql:insert into orders
                          smtp:mail
                        Start the integration with --stub=sql,smtp, or add --allow-remote to call them""");
        assertThat(sent).isEmpty();

        assertThat(replay(Map.of("001.json", "ok"), "shop", "--endpoint=orders", "--from=" + dir, "--allow-remote")).isZero();
        assertThat(sent).hasSize(1);
    }

    @Test
    void usageErrors() throws Exception {
        record(1, "{\"id\": 1}", null);

        assertThatThrownBy(() -> replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir))
                .isInstanceOf(CliException.class).hasMessageContaining("has no recorded answers")
                .hasMessageContaining("--with-reply");
        assertThatThrownBy(() -> replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir.resolve("nope")))
                .isInstanceOf(CliException.class).hasMessageContaining("does not exist");
        assertThatThrownBy(() -> replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir, "--ignore=at"))
                .isInstanceOf(CliException.class).hasMessageContaining("such as /createdAt");
        record(2, "{\"id\": 2}", "ok");
        assertThatThrownBy(() -> replay(Map.of(), "shop", "--endpoint=order", "--from=" + dir))
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.NOT_FOUND))
                .hasMessageContaining("The routes are: orders");
        assertThat(sent).isEmpty();
    }

    @Test
    void aRouteThatTakesHttpRequests() throws Exception {
        List<String> requests = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + body + " "
                         + exchange.getRequestHeaders().getFirst("country") + " "
                         + exchange.getRequestHeaders().containsKey("full"));
            boolean failed = body.contains("bad");
            byte[] answer = (failed ? "" : "{\"id\":1}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(failed ? 500 : 200, failed ? -1 : answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            JsonObject status = ExternalCallsTest.status(Map.of(), Map.of());
            status.put("context", new JsonObject(Map.of("name", "shop")));
            status.putAll(HttpRouteTest.status(url, "Camel", Map.of("orders", "platform-http:///orders/%7Bid%7D")));
            writeStatusFile(TEST_PID, status);
            structure = ExternalCallsTest.structure(ExternalCallsTest.route("orders", "platform-http:/orders/{id}"));
            recordRequest(1, "", new TraceRecorder.Request("GET", "/orders/a%20b", "full=a|b"), "{\"id\": 1}");
            recordRequest(2, "bad", new TraceRecorder.Request("POST", "/orders/2", null), "!No quantity");
            recordRequest(3, "{}", new TraceRecorder.Request("POST", "/orders/3", null), "{\"id\": 3}");
            recordRequest(4, "{}", new TraceRecorder.Request("POST", "/shipping/3", null), "ok");
            record(5, "{}", "ok");

            int exit = replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir);

            assertThat(exit).isEqualTo(CliExitCode.FAILURE);
            assertThat(printer.getStdout().lines()).containsExactly(
                    "001  same  GET /orders/a%20b",
                    "002  same  POST /orders/2 (status code 500, the body was not recorded)",
                    "003  different  POST /orders/3",
                    "     body /id",
                    "       recorded  3",
                    "       now       1",
                    "004  different  POST /shipping/3 (route orders serves /orders/{id} only)",
                    "005  skipped (no HTTP request was recorded: there is no 005.request.properties)",
                    "2 of 4 the same (1 skipped)");
            // a header that the server made of the query is left out, and a request of another route is not sent
            assertThat(requests).containsExactly("GET /orders/a%20b?full=a%7Cb  DK false", "POST /orders/2 bad DK true",
                    "POST /orders/3 {} DK true");
            assertThat(sent).isEmpty();

            // an HTTP request cannot carry the recorded calls: the integration gets them before it (CAMEL-29022)
            recordCalls(1);
            replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir);
            assertThat(sent).hasSize(8);
            // before and after each request, also of a message that made no calls when it was recorded
            assertThat(sent.get(0).getString("route")).isEqualTo("orders");
            assertThat((JsonArray) sent.get(0).get("calls")).hasSize(1);
            assertThat(sent.get(1).keySet()).doesNotContain("route", "calls");
        } finally {
            server.stop(0);
        }

        // the integration is gone
        assertThatThrownBy(() -> replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir))
                .isInstanceOf(CliException.class).hasMessageStartingWith("No answer from the HTTP server http://127.0.0.1:");
    }

    private void recordRequest(int number, String message, TraceRecorder.Request request, String reply) throws Exception {
        record(number, message, reply);
        TraceRecorder.write(dir, number, new TraceRecorder.Message(
                "E" + number, message, Map.of("country", "DK", "full", "a|b", "id", "x"), null, request, null));
    }

    @Test
    void anHttpRouteThatDoesNotAnswerInTime() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try {
                done.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.start();
        try {
            JsonObject status = HttpRouteTest.status("http://127.0.0.1:" + server.getAddress().getPort(), "Camel",
                    Map.of("orders", "platform-http:///orders"));
            status.put("context", new JsonObject(Map.of("name", "shop")));
            writeStatusFile(TEST_PID, status);
            structure = ExternalCallsTest.structure(ExternalCallsTest.route("orders", "platform-http:/orders"));
            recordRequest(1, "", new TraceRecorder.Request("GET", "/orders", null), "ok");

            int exit = replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir, "--timeout=100");

            assertThat(exit).isEqualTo(CliExitCode.FAILURE);
            assertThat(printer.getStdout()).contains("001  different  GET /orders (no answer within 100 millis)");
        } finally {
            done.countDown();
            server.stop(0);
        }
    }

    @Test
    void anHttpRouteWithoutAServer() throws Exception {
        structure = ExternalCallsTest.structure(ExternalCallsTest.route("orders", "platform-http:/orders"));
        record(1, "{}", "ok");

        assertThatThrownBy(() -> replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir))
                .isInstanceOf(CliException.class)
                .hasMessageStartingWith(
                        "Route orders takes HTTP requests, but the port of the HTTP server of shop is not known");
    }

    @Test
    void nothingCompared() throws Exception {
        record(1, "{}", "ok");

        JsonObject unread = answer("[Body is instance of java.io.InputStream]");
        CamelReplayAction command = new CamelJBangMain().withPrinter(printer).command(new CamelReplayAction());
        CommandLineTestHelper.parse(command, "shop", "--endpoint=orders", "--from=" + dir);
        int exit = callWithResponses(command,
                action -> "route-structure".equals(action.getString("action")) ? structure : unread);

        assertThat(exit).isEqualTo(CliExitCode.FAILURE);
        assertThat(printer.getStdout()).contains("001  skipped (the answer cannot be compared", "0 of 0 the same (1 skipped)");
    }
}
