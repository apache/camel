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

    @Test
    void aCall() throws Exception {
        JsonObject call = traced("sql:select?password=secret&x=1", "7", """
                {"type": "java.util.ArrayList", "value": "[{ID=7}]", "json": [{"ID": 7}],
                 "jsonTypes": {"/*": "org.foo.CaseInsensitiveRow"}}""");

        JsonArray calls = RecordedCalls.of(new JsonArray(List.of(call)), true);

        JsonObject expected = (JsonObject) Jsoner.deserialize("""
                {"step": "lookup", "endpoint": "sql:select?password=xxxxxx&x=1", "elapsed": 38,
                 "request": {"headers": {"id": 7, "token": "xxxxxx"}, "body": "7"},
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

        JsonArray calls = RecordedCalls.of(new JsonArray(List.of(call)), false);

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

        JsonArray calls = RecordedCalls.of(new JsonArray(List.of(failed, running)), false);

        assertThat(((JsonObject) calls.get(0)).<JsonObject> getMap("exception")).containsEntry("message", "refused");
        assertThat(((JsonObject) calls.get(0))).doesNotContainKey("answer");
        assertThat(((JsonObject) calls.get(1)).keySet()).containsExactlyInAnyOrder("step", "endpoint", "request");
    }

    @Test
    void noFileWithoutCallsAndABadFile() throws Exception {
        RecordedCalls.write(dir, 1, RecordedCalls.of(null, false));
        assertThat(dir).isEmptyDirectory();

        Files.writeString(dir.resolve("001.calls.json"), "{}");
        assertThatThrownBy(() -> RecordedCalls.read(dir, "001")).isInstanceOf(IOException.class)
                .hasMessageStartingWith("Not a JSON list: ");
    }
}
