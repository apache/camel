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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;
import org.apache.camel.dsl.jbang.core.commands.action.ReplyComparison.Difference;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-29030: which messages a replay sends, and how long its answer is.
 */
class ReplayAnswerTest {

    private static List<String> names(int from, int to) {
        return IntStream.rangeClosed(from, to).mapToObj(i -> String.format("%03d", i)).toList();
    }

    private static Result different(String message, int differences, String value) {
        List<Difference> list = new ArrayList<>();
        for (int i = 0; i < differences; i++) {
            list.add(new Difference("body /" + i, value, "1", null));
        }
        return new Result(message, Result.DIFFERENT, list, null, null, List.of(), List.of(), List.of());
    }

    @Test
    void theMessagesToReplay() {
        List<String> names = new ArrayList<>(names(1, 12));
        names.add("large");

        assertThat(ReplayTools.select(names, null)).isEqualTo(names);
        assertThat(ReplayTools.select(names, "all")).isEqualTo(names);
        assertThat(ReplayTools.select(names, "003")).containsExactly("003");
        assertThat(ReplayTools.select(names, "3")).containsExactly("003");
        assertThat(ReplayTools.select(names, "large, 011-099, 2")).containsExactly("002", "011", "012", "large");
        for (String wrong : List.of("13", "x", "5-3", "-")) {
            assertThatThrownBy(() -> ReplayTools.select(names, wrong)).as(wrong)
                    .isInstanceOf(ToolExecutionException.class)
                    .hasMessage("No message " + wrong + " in the recording. It has 001-012,large");
        }
        assertThat(ReplayTools.ranges(List.of("001", "003", "004", "a", "b"))).isEqualTo("001,003-004,a,b");
    }

    @Test
    void severalMessagesAreCut() {
        List<Result> results = names(1, 15).stream().map(n -> different(n, 12, "x".repeat(300))).toList();

        JsonObject answer = ReplayTools.answer("orders", "recordings/orders", results, names(16, 40));

        assertThat(answer.getInteger("messages")).isEqualTo(15);
        assertThat(answer.getInteger("different")).isEqualTo(15);
        JsonArray shown = (JsonArray) answer.get("results");
        assertThat(shown).hasSize(10);
        JsonObject first = (JsonObject) shown.get(0);
        assertThat((JsonArray) first.get("differences")).hasSize(10);
        assertThat(first.getInteger("moreDifferences")).isEqualTo(2);
        assertThat(((JsonObject) ((JsonArray) first.get("differences")).get(0)).getString("recorded"))
                .isEqualTo("x".repeat(200) + "... (300 characters)");
        assertThat(answer.getString("notShown")).startsWith("011-015:");
        assertThat(answer.getString("next")).endsWith("messages=016-040");
    }

    @Test
    void oneMessageHasItsValues() {
        JsonObject answer = ReplayTools.answer("orders", "recordings/orders",
                List.of(different("003", 12, "x".repeat(300))), List.of());

        JsonObject result = (JsonObject) ((JsonArray) answer.get("results")).get(0);
        assertThat((JsonArray) result.get("differences")).hasSize(12);
        assertThat(result).doesNotContainKey("moreDifferences");
        assertThat(result.toString()).contains("x".repeat(300));
        assertThat(answer).doesNotContainKeys("notShown", "next");
    }

    @Test
    void theStubAnswersOfCamelRun(@TempDir Path dir) {
        assertThat(AuthoringTools.stubArguments("http", " ", dir)).containsExactly("--stub=http");
        assertThat(AuthoringTools.stubArguments(null, "recordings/orders", dir))
                .containsExactly("--stub-answers=" + AuthoringTools.resolveFile(dir, "recordings/orders"));
        assertThatThrownBy(() -> AuthoringTools.stubArguments(null, "../other", dir))
                .isInstanceOf(ToolExecutionException.class).hasMessageContaining("must stay inside the directory");
    }

    @Test
    void theStubOfCamelRun() {
        assertThat(AuthoringTools.stubArguments(null)).isEmpty();
        assertThat(AuthoringTools.stubArguments("http, sql")).containsExactly("--stub=http,sql");
        assertThatThrownBy(() -> AuthoringTools.stubArguments("http --dep=x"))
                .isInstanceOf(ToolExecutionException.class).hasMessageContaining("names of components");
    }
}
