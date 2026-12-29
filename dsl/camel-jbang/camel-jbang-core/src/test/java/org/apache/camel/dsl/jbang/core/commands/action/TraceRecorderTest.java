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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.cli.connector.RepeatedSend;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-26805: the input messages of a route from the traces, as a folder camel cmd send sends again.
 */
class TraceRecorderTest {

    @TempDir
    Path dir;

    /** A trace event, as the backlog tracer writes it: the body escaped as the tracer does. */
    static JsonObject trace(boolean first, String route, String exchangeId, String body, Map<String, Object> headers) {
        JsonArray list = new JsonArray();
        headers.forEach((k, v) -> {
            JsonObject h = new JsonObject();
            h.put("key", k);
            h.put("type", v.getClass().getName());
            h.put("value", v);
            list.add(h);
        });
        JsonObject b = new JsonObject();
        b.put("type", "java.lang.String");
        b.put("value", body != null ? Jsoner.escape(body) : null);
        JsonObject message = new JsonObject();
        message.put("exchangeId", exchangeId);
        if (!list.isEmpty()) {
            message.put("headers", list);
        }
        message.put("body", b);
        JsonObject jo = new JsonObject();
        jo.put("first", first);
        jo.put("routeId", route);
        jo.put("message", message);
        return jo;
    }

    /** A line of the trace file: a batch of traces. */
    static String line(JsonObject... traces) {
        JsonObject root = new JsonObject();
        root.put("traces", new JsonArray(List.of(traces)));
        return root.toJson();
    }

    @Test
    void theMessagesAsTheyEnteredTheRoute() {
        String order = "{\"id\": 1, \"note\": \"a \\\"quoted\\\" word\"}";
        List<String> lines = List.of(
                line(trace(true, "orders", "E1", order, Map.of("country", "DK", "CamelHttpUri", "/x")),
                        // a step inside the route: not the input
                        trace(false, "orders", "E1", "changed", Map.of())),
                line(trace(true, "shipping", "E1", "to ship", Map.of()),
                        trace(true, "orders", "E2", "<order id=\"2\"/>", Map.of())),
                // the same exchange back in the route: the first time counts
                line(trace(true, "orders", "E1", "again", Map.of())),
                "not json");

        List<TraceRecorder.Message> messages = TraceRecorder.messages(lines, "orders", false, new HashSet<>());

        assertThat(messages).extracting(TraceRecorder.Message::exchangeId).containsExactly("E1", "E2");
        assertThat(messages.get(0).body()).isEqualTo(order);
        // the headers of Camel would change what a send does
        assertThat(messages.get(0).headers()).containsExactly(Map.entry("country", "DK"));
        assertThat(messages.get(1).body()).isEqualTo("<order id=\"2\"/>");
    }

    @Test
    void aBodyTheTracerCutOrDidNotReadIsRefused() {
        List<String> lines = List.of(line(
                trace(true, "orders", "E1", "abc... [Body clipped after 3 chars, total length is 40000]", Map.of()),
                trace(true, "orders", "E2", "[Body is instance of java.io.InputStream]", Map.of()),
                trace(true, "orders", "E3", null, Map.of())));

        List<TraceRecorder.Message> messages = TraceRecorder.messages(lines, "orders", false, new HashSet<>());

        assertThat(messages.get(0).refused()).isEqualTo("the tracer cut its body (raise camel.trace.bodyMaxChars)");
        assertThat(messages.get(0).body()).isNull();
        assertThat(messages.get(1).refused()).isEqualTo(
                "the tracer did not read its body (Body is instance of java.io.InputStream; see"
                                                        + " camel.trace.bodyIncludeStreams, bodyIncludeFiles and bodyMaxChars)");
        // a null body is an empty message
        assertThat(messages.get(2).refused()).isNull();
        assertThat(messages.get(2).body()).isEmpty();
    }

    @Test
    void maskHidesTheValuesOfSensitiveHeaders() {
        List<String> lines = List.of(line(
                trace(true, "orders", "E1", "x", Map.of("Authorization", "Bearer abc", "apiKey", "k", "country", "DK"))));

        Map<String, String> headers = TraceRecorder.messages(lines, "orders", true, new HashSet<>()).get(0).headers();

        assertThat(headers).containsEntry("Authorization", TraceRecorder.MASKED).containsEntry("apiKey", TraceRecorder.MASKED)
                .containsEntry("country", "DK");
    }

    @Test
    void maskHidesTheValuesOfCredentialHeadersOfHttp() {
        // CAMEL-28897: these are no names of a sensitive option, but carry a session or a token
        List<String> lines = List.of(line(
                trace(true, "orders", "E1", "x",
                        Map.of("Cookie", "JSESSIONID=abc", "Set-Cookie", "JSESSIONID=abc", "X-Api-Key", "k",
                                "X-Amz-Security-Token", "t", "Idempotency-Key", "42"))));

        assertThat(TraceRecorder.messages(lines, "orders", true, new HashSet<>()).get(0).headers())
                .containsOnly(
                        Map.entry("Cookie", TraceRecorder.MASKED), Map.entry("Set-Cookie", TraceRecorder.MASKED),
                        Map.entry("X-Api-Key", TraceRecorder.MASKED),
                        Map.entry("X-Amz-Security-Token", TraceRecorder.MASKED),
                        // not a secret
                        Map.entry("Idempotency-Key", "42"));
    }

    @Test
    void writtenAsCamelCmdSendReadsThem() throws Exception {
        Path folder = dir.resolve("feeds/orders");
        assertThat(TraceRecorder.hasMessages(folder)).isFalse();

        TraceRecorder.write(folder, 1, new TraceRecorder.Message("E1", "{\"id\": 1}", Map.of("country", "DK"), null));
        TraceRecorder.write(folder, 2, new TraceRecorder.Message("E2", "<order/>", Map.of(), null));
        TraceRecorder.write(folder, 3, new TraceRecorder.Message("E3", "hello", Map.of("a b", "c=d"), null));

        assertThat(folder.resolve("001.json")).hasContent("{\"id\": 1}");
        assertThat(folder.resolve("001.properties")).hasContent("country=DK");
        assertThat(folder.resolve("002.xml")).hasContent("<order/>");
        assertThat(folder.resolve("002.properties")).doesNotExist();
        assertThat(folder.resolve("003.txt")).hasContent("hello");
        // escaped as properties are, so they load back as they were
        assertThat(folder.resolve("003.properties")).hasContent("a\\ b=c\\=d");
        assertThat(TraceRecorder.hasMessages(folder)).isTrue();
    }

    @Test
    void theExtensionOfABody() {
        assertThat(TraceRecorder.extension("  [1, 2]")).isEqualTo("json");
        assertThat(TraceRecorder.extension("{not json")).isEqualTo("txt");
        assertThat(TraceRecorder.extension("<a/>")).isEqualTo("xml");
        assertThat(TraceRecorder.extension("")).isEqualTo("txt");
    }

    @Test
    void anEmptyFolderOrOneWithOtherFilesHasNoMessages() throws Exception {
        Files.createDirectories(dir.resolve("f"));
        Files.writeString(dir.resolve("f/README.md"), "x");

        assertThat(TraceRecorder.hasMessages(dir.resolve("f"))).isFalse();
    }

    /** The event as the exchange leaves the route, with its answer or the exception it failed with. */
    static JsonObject last(String route, String exchangeId, String body, Map<String, Object> headers, String exception) {
        JsonObject jo = trace(false, route, exchangeId, body, headers);
        jo.put("last", true);
        jo.put("done", true);
        if (exception != null) {
            JsonObject e = new JsonObject();
            e.put("type", "java.lang.IllegalArgumentException");
            e.put("message", exception);
            jo.put("exception", e);
        }
        return jo;
    }

    @Test
    void theMessagesWithWhatTheRouteAnswered() {
        Map<String, TraceRecorder.Entered> pending = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();

        List<TraceRecorder.Recorded> first = TraceRecorder.exchanges(List.of(
                line(trace(true, "orders", "E1", "one", Map.of()), trace(true, "orders", "E2", "two", Map.of()),
                        // another route of the same exchange
                        last("shipping", "E1", "not this one", Map.of(), null),
                        last("orders", "E2", null, Map.of(), "No quantity in E2"))),
                "orders", false, seen, pending);

        assertThat(first).hasSize(1);
        assertThat(first.get(0).message().body()).isEqualTo("two");
        assertThat(first.get(0).reply().exceptionType()).isEqualTo("java.lang.IllegalArgumentException");
        // the id of the exchange is another one each time
        assertThat(first.get(0).reply().exceptionMessage()).isEqualTo("No quantity in <exchangeId>");
        assertThat(pending).containsOnlyKeys("E1");

        // the answer comes in a later line, with the status code as the only header of Camel
        List<TraceRecorder.Recorded> second = TraceRecorder.exchanges(List.of(
                line(last("orders", "E1", "done", Map.of("CamelHttpResponseCode", 201, "CamelHttpUri", "/x", "a", "b"), null))),
                "orders", false, seen, pending);

        assertThat(second).hasSize(1);
        assertThat(second.get(0).message().body()).isEqualTo("one");
        assertThat(second.get(0).reply().body()).isEqualTo("done");
        assertThat(second.get(0).reply().headers())
                .containsOnly(Map.entry("CamelHttpResponseCode", "201"), Map.entry("a", "b"));
        assertThat(pending).isEmpty();
    }

    @Test
    void anEventThatWasNotCompleteIsNoAnswer() {
        JsonObject last = last("orders", "E1", "done", Map.of(), null);
        last.put("done", false);

        List<TraceRecorder.Recorded> answer = TraceRecorder.exchanges(
                List.of(line(trace(true, "orders", "E1", "one", Map.of()), last)), "orders", false, new HashSet<>(),
                new LinkedHashMap<>());

        // the exception it may have failed with is not known
        assertThat(answer).hasSize(1);
        assertThat(answer.get(0).reply()).isNull();
    }

    @Test
    void aMapIsAnsweredAsJson() {
        JsonObject body = new JsonObject();
        body.put("type", "java.util.LinkedHashMap");
        body.put("value", "{qty=2}");
        body.put("json", new JsonObject(Map.of("qty", 2)));
        JsonObject message = new JsonObject();
        message.put("body", body);

        assertThat(TraceRecorder.reply(message, null, false).body()).isEqualTo("{\"qty\":2}");
    }

    @Test
    void whatTheSourceGave() throws Exception {
        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("CamelAwsSqsMessageId", "abc");
        headers.put("CamelMessageTimestamp", 1735689600000L);
        headers.put("CamelAwsSqsAttributes", new JsonObject(Map.of("SentTimestamp", "17", "apiKey", "k1")));
        headers.put("CamelKafkaManualCommit", "org.foo.Commit@1b2c3d");
        headers.put("country", "DK");
        headers.put("lines", 3);
        headers.put("tenant", new JsonArray(List.of(65, 66)));
        headers.put("raw", new JsonArray(List.of(-1, 66)));
        JsonObject trace = trace(true, "orders", "E1", "{TOTAL=5}", headers);
        JsonObject traced = trace.getMap("message");
        for (Object o : traced.<Collection<Object>> getCollection("headers")) {
            if (o instanceof JsonObject h && "CamelKafkaManualCommit".equals(h.getString("key"))) {
                h.put("type", "org.foo.Commit");
            } else if (o instanceof JsonObject h && h.get("value") instanceof JsonArray) {
                h.put("type", "byte[]");
            }
        }
        JsonObject body = traced.getMap("body");
        body.put("type", "org.springframework.util.LinkedCaseInsensitiveMap");
        body.put("json", new JsonObject(Map.of("TOTAL", 5)));
        body.put("jsonTypes", new JsonObject(Map.of("/TOTAL", "java.math.BigDecimal")));

        TraceRecorder.Message message = TraceRecorder.messages(List.of(line(trace)), "orders", true, new HashSet<>()).get(0);
        TraceRecorder.write(dir, 1, message);
        TraceRecorder.writeSource(dir, 1, message.source());

        assertThat(dir.resolve("001.json")).hasContent("{\"TOTAL\":5}");
        // the text of a message is as before
        assertThat(TraceRecorder.readProperties(dir.resolve("001.properties"))).containsOnly(Map.entry("country", "DK"),
                Map.entry("lines", "3"), Map.entry("tenant", "AB"), Map.entry("raw", "[-1, 66]"));
        TraceRecorder.Source source = TraceRecorder.readSource(dir, "001");
        assertThat(source.headers().keySet()).containsExactlyInAnyOrder("CamelAwsSqsMessageId", "CamelMessageTimestamp",
                "CamelAwsSqsAttributes", "raw");
        assertThat(source.headers().getLong("CamelMessageTimestamp")).isEqualTo(1735689600000L);
        assertThat(source.headers().get("CamelAwsSqsAttributes")).isEqualTo(Map.of("SentTimestamp", "17", "apiKey", "xxxxxx"));
        assertThat(source.types()).containsEntry("body", "CaseInsensitiveMap")
                .containsEntry("body/TOTAL", "java.math.BigDecimal")
                .containsEntry("header/CamelMessageTimestamp", "java.lang.Long")
                .containsEntry("header/CamelAwsSqsAttributes", "Map")
                .containsEntry("header/tenant", "byte[]").containsEntry("header/raw", "byte[]")
                .containsEntry("header/lines", "java.lang.Integer")
                // it has no text, so a replay says that it is not there
                .containsEntry("header/CamelKafkaManualCommit", "org.foo.Commit")
                .doesNotContainKey("header/country");
        assertThat(TraceRecorder.hasMessages(dir)).isTrue();
        assertThat(RepeatedSend.isMessage("001.source.json")).isFalse();
        assertThat(TraceRecorder.readSource(dir, "002")).isNull();
    }

    /** The event as a message comes in over HTTP. */
    private static JsonObject request(String exchangeId, String body, Map<String, Object> headers) {
        JsonObject jo = trace(true, "orders", exchangeId, body, headers);
        jo.put("endpointUri", "platform-http:///orders/%7Bid%7D");
        return jo;
    }

    @Test
    void theRequestOfAMessageThatCameInOverHttp() throws Exception {
        JsonObject direct = trace(true, "orders", "E4", "x", Map.of("CamelHttpMethod", "GET", "CamelHttpUri", "/web"));
        direct.put("endpointUri", "direct://orders");
        List<String> lines = List.of(line(
                request("E1", null, Map.of("CamelHttpMethod", "GET", "CamelHttpUri", "/orders/a%20b?full=true&token=abc",
                        "CamelHttpRawQuery", "full=true&token=abc", "CamelHttpQuery", "decoded")),
                request("E2", "{}", Map.of("CamelHttpMethod", "PUT", "CamelHttpUri", "/orders/1")),
                request("E3", "{}", Map.of("CamelHttpMethod", "PUT", "CamelHttpUri", "/orders/1", "CamelHttpQuery", "a=b")),
                // called by an HTTP route: the request is not one of this route
                direct));

        List<TraceRecorder.Message> messages = TraceRecorder.messages(lines, "orders", false, new HashSet<>());

        assertThat(messages).extracting(TraceRecorder.Message::request).containsExactly(
                new TraceRecorder.Request("GET", "/orders/a%20b", "full=true&token=abc"),
                new TraceRecorder.Request("PUT", "/orders/1", null),
                new TraceRecorder.Request("PUT", "/orders/1", "a=b"), null);
        TraceRecorder.Message masked = TraceRecorder.messages(lines, "orders", true, new HashSet<>()).get(0);
        assertThat(masked.request().query()).isEqualTo("full=true&token=" + TraceRecorder.MASKED);

        TraceRecorder.write(dir, 1, messages.get(0));
        TraceRecorder.write(dir, 2, messages.get(3));
        assertThat(dir.resolve("001.request.properties"))
                .hasContent("method=GET\npath=/orders/a%20b\nquery=full\\=true&token\\=abc");
        assertThat(TraceRecorder.readRequest(dir, "001")).isEqualTo(messages.get(0).request());
        assertThat(dir.resolve("002.request.properties")).doesNotExist();
        assertThat(TraceRecorder.readRequest(dir, "002")).isNull();
    }

    @Test
    void aFormIsSavedAsTheClientSentIt() {
        JsonObject trace
                = request("E1", "{name=Bo, tag=[a, b&c]}", Map.of("CamelHttpMethod", "POST", "CamelHttpUri", "/orders/1",
                        "Content-Type", "application/x-www-form-urlencoded",
                        "name", "Bo K\u00f8ge", "a b", "50%", "token", "abc"));
        Map<String, Object> fields = new LinkedHashMap<>();
        // as Spring Boot has it: not decoded, but the headers are
        fields.put("name", "Bo+K%C3%B8ge");
        fields.put("a+b", "50%25");
        fields.put("token", "abc");
        fields.put("tag", List.of("a", "b&c"));
        JsonObject message = trace.getMap("message");
        JsonObject body = message.getMap("body");
        body.put("type", "java.util.HashMap");
        body.put("json", new JsonObject(fields));

        assertThat(TraceRecorder.messages(List.of(line(trace)), "orders", false, new HashSet<>()).get(0).body())
                .isEqualTo("name=Bo+K%C3%B8ge&a+b=50%25&token=abc&tag=a&tag=b%26c");
        assertThat(TraceRecorder.messages(List.of(line(trace)), "orders", true, new HashSet<>()).get(0).body())
                .contains("token=" + TraceRecorder.MASKED);
        // an older version does not trace the fields
        body.remove("json");
        assertThat(TraceRecorder.messages(List.of(line(trace)), "orders", false, new HashSet<>()).get(0).refused())
                .contains("does not have the fields of its form");
    }

    @Test
    void anObjectWithoutTextIsRefused() {
        JsonObject message = trace(false, "orders", "E1", "com.foo.Order@1b2c3d", Map.of()).getMap("message");

        assertThat(TraceRecorder.reply(message, null, false).refused())
                .isEqualTo("its body is an object that has no text (com.foo.Order)");
        message = trace(false, "orders", "E1", "me@cafe", Map.of()).getMap("message");
        assertThat(TraceRecorder.reply(message, null, false).body()).isEqualTo("me@cafe");
    }

    @Test
    void theStatusCodeOfAnError() throws Exception {
        TraceRecorder.Reply reply = TraceRecorder.reply(
                last("orders", "E1", null, Map.of("CamelHttpResponseCode", 404, "a", "b"), "x").getMap("message"),
                new JsonObject(Map.of("type", "a.B", "message", "No order")), false);

        TraceRecorder.writeReply(dir, 1, reply);

        assertThat(reply.headers()).containsOnly(Map.entry("CamelHttpResponseCode", "404"));
        assertThat(TraceRecorder.readReply(dir, "001")).isEqualTo(reply);
    }

    @Test
    void theAnswerIsReadAsItWasWritten() throws Exception {
        Files.createDirectories(dir);
        TraceRecorder.Reply ok
                = new TraceRecorder.Reply("{\"a\": 1}", Map.of("Content-Type", "application/json"), null, null, null);
        TraceRecorder.Reply failed
                = new TraceRecorder.Reply(null, Map.of(), "java.io.IOException", "a = b \u00f8 \u20ac", null);

        TraceRecorder.writeReply(dir, 1, ok);
        TraceRecorder.writeReply(dir, 2, failed);

        assertThat(dir.resolve("001.reply.json")).hasContent("{\"a\": 1}");
        assertThat(dir.resolve("001.reply.properties")).hasContent("Content-Type=application/json");
        assertThat(TraceRecorder.readReply(dir, "001")).isEqualTo(ok);
        assertThat(TraceRecorder.readReply(dir, "002")).isEqualTo(failed);
        assertThat(TraceRecorder.readReply(dir, "003")).isNull();
        assertThat(TraceRecorder.hasMessages(dir)).isTrue();
    }
}
