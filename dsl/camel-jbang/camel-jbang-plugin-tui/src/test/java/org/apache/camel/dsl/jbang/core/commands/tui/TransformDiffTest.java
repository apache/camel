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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.util.List;
import java.util.Map;

import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** F7 on the Transform screen: what a step changed, as the diff of its input and its output. */
class TransformDiffTest {

    private static JsonObject ok(String key, Object value) {
        JsonObject answer = new JsonObject();
        answer.put("status", "ok");
        answer.put(key, value);
        return answer;
    }

    private static List<String> lines(List<EditDiff.DiffEntry> entries) {
        return entries.stream().map(e -> e.type() + " " + e.text()).toList();
    }

    @Test
    void aMappingShowsTheFieldsItChanged() {
        String input = "{\"sku\": \"mug\", \"qty\": 2, \"price\": 5, \"note\": \"gift\"}";
        // a groovy step answers a Map, which the pane shows as pretty JSON, as the input
        JsonObject answer = ok("result", Map.of("sku", "MUG", "qty", 2, "price", 5, "note", "gift"));

        List<EditDiff.DiffEntry> diff = TransformDiff.of(input, answer);

        // the keys are sorted on both sides: only the changed value is a changed line
        assertThat(lines(diff)).contains("-   \"sku\": \"mug\"", "+   \"sku\": \"MUG\"")
                .anyMatch(l -> l.startsWith("  ") && l.contains("\"qty\": 2"));
        assertThat(EditDiff.summary(diff)).isEqualTo("+1 -1");
        assertThat(diff.get(0)).isNotEqualTo(TransformDiff.NOTHING_IN_COMMON);
    }

    /**
     * A key added after another changes the comma of that one: the diff leaves the commas out, so only the key shows.
     */
    @Test
    void anAddedKeyIsTheOnlyChange() {
        JsonObject answer = ok("result", "[{\"sku\": \"MUG\", \"total\": 20}]");

        List<EditDiff.DiffEntry> diff = TransformDiff.of("[{\"sku\": \"MUG\"}]", answer);

        assertThat(EditDiff.summary(diff)).isEqualTo("+1 -0");
        assertThat(lines(diff)).contains("+     \"total\": 20", "      \"sku\": \"MUG\"");
    }

    @Test
    void aStepThatChangesTheFormatHasNoLineInCommon() {
        JsonObject answer = ok("output", "<order><sku>MUG</sku></order>");

        List<EditDiff.DiffEntry> diff = TransformDiff.of("{\"sku\": \"MUG\"}", answer);

        assertThat(diff.get(0)).isEqualTo(TransformDiff.NOTHING_IN_COMMON);
        assertThat(lines(diff)).contains("+ <order><sku>MUG</sku></order>");
    }

    @Test
    void aStepWithoutOutputHasNoDiff() {
        JsonObject failed = new JsonObject();
        failed.put("status", "error");
        failed.put("error", "it failed");

        assertThat(TransformDiff.of("x", failed)).isNull();
        assertThat(TransformDiff.of("x", null)).isNull();
        assertThat(TransformDiff.of(null, ok("result", "x"))).isNull();
        assertThat(TransformDiff.of("same", ok("result", "same"))).isEmpty();
    }
}
