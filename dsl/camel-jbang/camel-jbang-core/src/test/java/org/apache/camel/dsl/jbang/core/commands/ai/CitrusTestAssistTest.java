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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.camel.dsl.jbang.assist.AssistProject;
import org.apache.camel.dsl.jbang.assist.CitrusAssist;
import org.apache.camel.dsl.jbang.assist.CitrusQuickDoc;
import org.apache.camel.dsl.jbang.assist.CompletionItem;
import org.apache.camel.dsl.jbang.assist.DocEntry;
import org.apache.camel.dsl.jbang.assist.SourceAssist;
import org.apache.camel.dsl.jbang.assist.SourceCompletions;
import org.apache.camel.dsl.jbang.assist.SourceCompletions.Completions;
import org.apache.camel.dsl.jbang.assist.XmlCompletions;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The completions and quick doc of a Citrus test in the editors of the CLI, from the test schema and catalog of Citrus
 * (CAMEL-28887).
 */
class CitrusTestAssistTest {

    private final CitrusAssist citrus = CitrusTestAssist.get();

    private static List<String> keys(List<CompletionItem> items) {
        return items.stream().map(CompletionItem::key).toList();
    }

    private static CompletionItem item(List<CompletionItem> items, String key) {
        return items.stream().filter(i -> i.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void theTopKeysOfATest() {
        List<CompletionItem> top = citrus.keys("", Set.of("description"));
        assertThat(keys(top)).contains("name", "actions", "variables", "endpoints", "finally")
                .doesNotContain("description");
        // the required name first
        assertThat(top.get(0).key()).isEqualTo("name");
        assertThat(item(top, "actions").type()).isEqualTo("array");
        assertThat(item(top, "actions").description()).isEqualTo("The test actions.");
    }

    @Test
    void theActionsAndTheirKeys() {
        assertThat(keys(citrus.keys("actions", Set.of()))).contains("echo", "http", "send", "receive", "sequential");
        assertThat(item(citrus.keys("actions", Set.of()), "http").type()).isEqualTo("object");

        List<CompletionItem> http = citrus.keys("actions/http", Set.of("client"));
        assertThat(keys(http)).contains("server", "sendRequest", "receiveResponse").doesNotContain("client");
        // the advanced keys last
        assertThat(http.get(http.size() - 1).group()).isEqualTo("advanced");

        assertThat(keys(citrus.keys("actions/http/sendRequest", Set.of()))).contains("GET", "POST");
        // the actions of a container
        assertThat(keys(citrus.keys("actions/sequential/actions", Set.of()))).contains("echo", "http");
        assertThat(keys(citrus.keys("actions/nothing", Set.of()))).isEmpty();
    }

    @Test
    void theEndpointsAndVariables() {
        assertThat(keys(citrus.keys("endpoints", Set.of()))).contains("http", "kafka", "name");
        assertThat(keys(citrus.keys("variables", Set.of()))).contains("name", "value");
    }

    @Test
    void theListsOfMaps() {
        assertThat(citrus.isList("actions")).isTrue();
        assertThat(citrus.isList("variables")).isTrue();
        assertThat(citrus.isList("endpoints")).isTrue();
        assertThat(citrus.isList("actions/sequential/actions")).isTrue();
        assertThat(citrus.isList("actions/http")).isFalse();
        assertThat(citrus.isList("")).isFalse();
    }

    @Test
    void theValuesOfAKey() {
        assertThat(keys(citrus.values("", "status"))).containsExactly("DRAFT", "READY_FOR_REVIEW", "FINAL", "DISABLED");
        assertThat(keys(citrus.values("endpoints", "autoClose"))).containsExactly("true", "false");
        assertThat(citrus.values("", "name")).isEmpty();
    }

    @Test
    void theFunctionsWithTheirArgumentsInOrder() {
        List<CompletionItem> functions = citrus.functions();
        CompletionItem changeDate = item(functions, "changeDate");
        assertThat(changeDate.description()).startsWith("citrus:changeDate(value, offset, dateFormat)\n");
        assertThat(changeDate.insertText()).isEqualTo("changeDate(" + XmlCompletions.CARET + ")");
        assertThat(item(functions, "randomUUID").insertText()).isEqualTo("randomUUID()");
    }

    @Test
    void theMatchersWithTheirClosingAt() {
        List<CompletionItem> matchers = citrus.matchers();
        assertThat(item(matchers, "greaterThan").insertText()).isEqualTo("greaterThan(" + XmlCompletions.CARET + ")@");
        assertThat(item(matchers, "ignore").insertText()).isEqualTo("ignore@");
        assertThat(item(matchers, "isNumber").insertText()).isEqualTo("isNumber()@");
    }

    @Test
    void theDocOfAnActionWithItsModule() {
        // one line each, as the quick doc panel shows them: the description, then the facts
        List<DocEntry> http = citrus.keyDoc("actions", "http");
        assertThat(http).extracting(DocEntry::title).containsOnly("http");
        assertThat(http).extracting(DocEntry::text).last().isEqualTo("Type: object   Module: citrus-http");
        assertThat(citrus.keyDoc("actions/http", "sendRequest"))
                .extracting(DocEntry::title).containsOnly("http:sendRequest");
        List<DocEntry> client = citrus.keyDoc("actions/http", "client");
        assertThat(client).extracting(DocEntry::title).containsOnly("client");
        assertThat(client).extracting(DocEntry::text).containsExactly(
                "The Http client. Uses an endpoint URI or references an endpoint name.", "Type: string");
        assertThat(http).extracting(DocEntry::text).noneMatch(text -> text.contains("\n"));
        assertThat(citrus.keyDoc("actions", "nothing")).isEmpty();
    }

    @Test
    void theDocOfAFunctionAndAMatcher() {
        // the call with the description, then the arguments, each a line of the quick doc panel
        List<DocEntry> changeDate = citrus.functionDoc("changeDate");
        assertThat(changeDate).extracting(DocEntry::title).containsOnly("Citrus function changeDate");
        assertThat(changeDate).hasSize(2);
        assertThat(changeDate.get(0).text()).startsWith("citrus:changeDate(value, offset, dateFormat) — ");
        assertThat(changeDate.get(1).text()).startsWith("value (").contains("   offset (", "   dateFormat (");
        assertThat(changeDate).extracting(DocEntry::text).noneMatch(text -> text.contains("\n"));
        assertThat(citrus.matcherDoc("greaterThan")).extracting(DocEntry::title)
                .containsOnly("Citrus validation matcher greaterThan");
        assertThat(citrus.matcherDoc("greaterThan").get(0).text()).startsWith("@greaterThan(");
        assertThat(citrus.functionDoc("nothing")).isEmpty();
    }

    /** The cursor where the | is, in a test the code assist completes with this assist, as camel edit does. */
    private static Completions at(String... lines) {
        SourceAssist assist = new SourceAssist(AssistProject.of(null));
        assist.setCitrusAssist(CitrusTestAssist.get());
        List<String> text = new ArrayList<>(List.of(lines));
        for (int row = 0; row < text.size(); row++) {
            int col = text.get(row).indexOf('|');
            if (col >= 0) {
                text.set(row, text.get(row).substring(0, col) + text.get(row).substring(col + 1));
                return SourceCompletions.at(assist, "orders.citrus.it.yaml", text, row, col, null);
            }
        }
        throw new IllegalArgumentException("no cursor");
    }

    @Test
    void aTestBeingWritten() {
        Completions action = at("name: orders", "actions:", "  - ht|");
        assertThat(action.matching()).extracting(CompletionItem::key).containsExactly("http");
        assertThat(action.editFor(action.matching().get(0)).text()).isEqualTo("  - http:\n      ");

        Completions key = at("name: orders", "actions:", "  - http:", "      client: orders", "      send|");
        assertThat(key.matching()).extracting(CompletionItem::key).contains("sendRequest", "sendResponse");

        Completions function = at("variables:", "  - name: id", "    value: \"citrus:randomNum|\"");
        assertThat(function.matching()).extracting(CompletionItem::key)
                .containsExactly("randomNumber", "randomNumberGenerator");

        List<String> lines = List.of("actions:", "  - http:", "      client: orders");
        List<DocEntry> doc = CitrusQuickDoc.forLine(CitrusTestAssist.get(), lines, 1);
        assertThat(doc).extracting(DocEntry::title).containsOnly("http");
        assertThat(doc).extracting(DocEntry::text).last().isEqualTo("Type: object   Module: citrus-http");
    }
}
