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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The calls of a route to external systems, as they are recorded (CAMEL-29022).
 */
class RecordedCallsTest {

    @TempDir
    Path dir;

    /** A call in a trace, with the body of the answer as the tracer wrote it. */
    static JsonObject traced(String endpoint, String request, String answer) throws Exception {
        return (JsonObject) Jsoner.deserialize("""
                {"nodeId": "lookup", "endpointUri": "%s", "elapsed": 38,
                 "request": {"headers": [{"key": "id", "type": "java.lang.Integer", "value": 7},
                                         {"key": "token", "type": "java.lang.String", "value": "abc"}],
                             "body": {"type": "java.lang.String", "value": "%s"}},
                 "answer": {"headers": [{"key": "id", "type": "java.lang.Integer", "value": 7},
                                        {"key": "rows", "type": "java.lang.Long", "value": 1},
                                        {"key": "apiKey", "type": "java.lang.String", "value": "secret"}],
                            "body": %s}}""".formatted(endpoint, request, answer));
    }

    /** The message as it entered the route: with the id, and not the token. */
    static JsonObject entered() throws Exception {
        return (JsonObject) Jsoner.deserialize("""
                {"headers": [{"key": "id", "type": "java.lang.Integer", "value": 7},
                             {"key": "gone", "type": "java.lang.String", "value": "x"}]}""");
    }

    @Test
    void aCall() throws Exception {
        JsonObject call = traced("sql:select?password=secret&x=1", "7", """
                {"type": "java.util.ArrayList", "value": "[{ID=7}]", "json": [{"ID": 7}],
                 "jsonTypes": {"/*": "org.foo.CaseInsensitiveRow"}}""");

        JsonArray calls = RecordedCalls.of(new JsonArray(List.of(call)), entered(), true);

        JsonObject expected = (JsonObject) Jsoner.deserialize("""
                {"step": "lookup", "endpoint": "sql:select?password=xxxxxx&x=1", "elapsed": 38,
                 "request": {"headers": {"id": 7, "token": "xxxxxx"}, "body": "7",
                             "changedHeaders": ["gone", "token"]},
                 "answer": {"headers": {"rows": 1, "apiKey": "xxxxxx"}, "removed": ["token"], "body": [{"ID": 7}],
                            "types": {"header/rows": "java.lang.Long", "body": "List",
                                      "body/*": "org.foo.CaseInsensitiveRow"}}}""");
        assertThat(Jsoner.deserialize(calls.toJson())).isEqualTo(new JsonArray(List.of(expected)));
        assertThat(RecordedCalls.elapsed(calls)).isEqualTo(38);
        assertThat(RecordedCalls.missing(calls)).isEmpty();

        RecordedCalls.write(dir, 1, calls);
        assertThat(RecordedCalls.read(dir, "001")).isEqualTo(new JsonArray(List.of(expected)));
        assertThat(RecordedCalls.read(dir, "002")).isNull();
        assertThat(TraceRecorder.hasMessages(dir)).isTrue();
    }

    @Test
    void anAnswerThatWasCut() throws Exception {
        JsonObject call = traced("http:shop", "7", """
                {"type": "java.lang.String", "value": "abc... [Body clipped after 3 chars, total length is 9]"}""");

        JsonArray calls = RecordedCalls.of(new JsonArray(List.of(call)), entered(), false);

        JsonObject answer = ((JsonObject) calls.get(0)).getMap("answer");
        assertThat(answer).doesNotContainKey("body");
        assertThat(RecordedCalls.missing(calls)).singleElement().asString().startsWith("http:shop: the tracer cut its body");
    }

    @Test
    void anExceptionAndACallThatWasNotDone() throws Exception {
        JsonObject failed = traced("http:shop", "7", "null");
        failed.remove("answer");
        failed.put("exception", new JsonObject(Map.of("type", "java.net.ConnectException", "message", "refused")));
        JsonObject running = traced("http:audit", "7", "null");
        running.remove("answer");
        running.remove("elapsed");

        JsonArray calls = RecordedCalls.of(new JsonArray(List.of(failed, running)), entered(), false);

        assertThat(((JsonObject) calls.get(0)).<JsonObject> getMap("exception")).containsEntry("message", "refused");
        assertThat(((JsonObject) calls.get(0))).doesNotContainKey("answer");
        assertThat(((JsonObject) calls.get(1)).keySet()).containsExactlyInAnyOrder("step", "endpoint", "request");
    }

    /** What the integration tells about the calls, compared with the recorded ones (CAMEL-29029). */
    @Test
    void whatIsSentNow() throws Exception {
        JsonArray calls = (JsonArray) Jsoner.deserialize("""
                [{"endpoint": "kafka:a", "request": {"headers": {"country": "DK", "at": 1, "token": "xxxxxx"},
                                                     "body": {"id": 1, "at": 2}}},
                 {"endpoint": "sql:select%20*%20from%20b", "request": {"body": "7"}},
                 {"endpoint": "sql:c", "request": {"body": "7"}}, {"endpoint": "sql:c", "request": {"body": "8"}},
                 {"endpoint": "http://e?bridgeEndpoint=true", "request": {"changedHeaders": ["CamelHttpPath", "CamelHttpQuery"],
                  "headers": {"CamelHttpPath": "/a", "CamelHttpQuery": "b=1"}}}]""");
        JsonObject played = (JsonObject) Jsoner.deserialize("""
                {"changed": [{"call": 0, "headers": [{"key": "country"}, {"key": "at", "value": 3},
                                                     {"key": "token", "value": "abc"}, {"key": "new", "value": [68, 75],
                                                      "type": "byte[]"}],
                              "body": {"type": "java.util.Map", "value": "x", "json": {"at": 5, "id": 2}}}],
                 "notCalled": [1, 3, 4],
                 "notRecorded": [{"endpoint": "http://d?x=a%2Bb"}, {"endpoint": "sql:c", "again": true},
                                 {"endpoint": "stub:log:x"}],
                 "notRestored": ["the answer of x"]}""");

        CallsComparison all = compare(calls, played, "/at", "header:At");

        assertThat(all.differences()).containsExactly(
                new ReplyComparison.Difference("header country", "DK", "(none)", "kafka:a"),
                new ReplyComparison.Difference("header new", "(none)", "DK", "kafka:a"),
                new ReplyComparison.Difference("body /id", "1", "2", "kafka:a"));
        assertThat(all.changes().stream().map(CallsComparison.Change::text)).containsExactly(
                "now calls http://d?x=a+b, which was not recorded", "calls sql:c more often than recorded",
                "no longer calls sql:select * from b", "calls sql:c less often than recorded",
                "no longer calls http://e/a?b=1&bridgeEndpoint=true");
        assertThat(all.gone()).containsExactly("sql:select%20*%20from%20b", "sql:c", "http://e?bridgeEndpoint=true");
        assertThat(all.notRestored()).containsExactly("the answer of x");

        // only what the route got no answer for is left
        CallsComparison answers = compare(calls, played, "calls");
        assertThat(answers.differences()).isEmpty();
        assertThat(answers.changes()).extracting(CallsComparison.Change::kind)
                .containsExactly(CallsComparison.Kind.NEW, CallsComparison.Kind.MORE);

        // the first calls only are recorded
        JsonArray many = new JsonArray(Collections.nCopies(500, calls.get(0)));
        CallsComparison cut = compare(many, new JsonObject(Map.of("notRecorded", played.get("notRecorded"))));
        assertThat(cut.isSame()).isTrue();
        assertThat(cut.notRestored()).hasSize(3).first().asString().contains("only the first 500 calls");
    }

    private static CallsComparison compare(JsonArray calls, JsonObject played, String... ignore) {
        return CallsComparison.of(calls, played, new ReplyComparison(List.of(ignore)), scheme -> !"log".equals(scheme));
    }

    @Test
    void noFileWithoutCallsAndABadFile() throws Exception {
        RecordedCalls.write(dir, 1, RecordedCalls.of(null, null, false));
        assertThat(dir).isEmptyDirectory();

        Files.writeString(dir.resolve("001.calls.json"), "{}");
        assertThatThrownBy(() -> RecordedCalls.read(dir, "001")).isInstanceOf(IOException.class)
                .hasMessageStartingWith("Not a JSON list: ");
    }
}
