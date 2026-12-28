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
import java.util.HashSet;
import java.util.List;
import java.util.Map;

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
}
