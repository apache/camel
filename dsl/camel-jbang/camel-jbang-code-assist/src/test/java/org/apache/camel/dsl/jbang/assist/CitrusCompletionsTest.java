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
package org.apache.camel.dsl.jbang.assist;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.camel.dsl.jbang.assist.SourceCompletions.Completions;
import org.apache.camel.dsl.jbang.assist.SourceCompletions.Edit;
import org.apache.camel.dsl.jbang.assist.SourceCompletions.Kind;
import org.apache.camel.dsl.jbang.assist.SourceCompletions.Language;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The completions and quick doc of a Citrus test (CAMEL-28887): where the cursor is, and what is asked of the
 * {@link CitrusAssist}, here one that records the questions.
 */
class CitrusCompletionsTest {

    private static final String TEST = "orders.citrus.it.yaml";

    /** A Citrus assist that answers each question with the question, so a test sees what was asked. */
    private static final class Recording implements CitrusAssist {
        private final List<String> asked = new ArrayList<>();

        @Override
        public List<CompletionItem> keys(String path, Set<String> existing) {
            asked.add("keys " + path + " " + existing);
            return List.of(item("echo", "object"), item("http", "object"), item("client", "string"),
                    item("variables", "array"), item("description", "string"));
        }

        @Override
        public List<CompletionItem> values(String path, String key) {
            asked.add("values " + path + " " + key);
            return List.of(item("POST", "string"), item("GET", "string"));
        }

        @Override
        public List<CompletionItem> functions() {
            asked.add("functions");
            return List.of(
                    new CompletionItem(
                            "randomNumber", null, null, null, false, null, null, false,
                            "randomNumber(" + XmlCompletions.CARET + ")"),
                    new CompletionItem("currentDate", null, null, null, false, null, null, false, "currentDate()"));
        }

        @Override
        public List<CompletionItem> matchers() {
            asked.add("matchers");
            return List.of(
                    new CompletionItem(
                            "greaterThan", null, null, null, false, null, null, false,
                            "greaterThan(" + XmlCompletions.CARET + ")@"),
                    new CompletionItem("ignore", null, null, null, false, null, null, false, "ignore@"));
        }

        @Override
        public boolean isList(String path) {
            return path.equals("actions") || path.endsWith("/actions") || path.equals("variables");
        }

        @Override
        public List<DocEntry> keyDoc(String path, String key) {
            return List.of(DocEntry.withTitle(path + " " + key, "key"));
        }

        @Override
        public List<DocEntry> functionDoc(String name) {
            return List.of(DocEntry.withTitle("function " + name, "function"));
        }

        @Override
        public List<DocEntry> matcherDoc(String name) {
            return List.of(DocEntry.withTitle("matcher " + name, "matcher"));
        }

        private static CompletionItem item(String key, String type) {
            return new CompletionItem(key, null, type, null, false, null, null);
        }
    }

    private final Recording citrus = new Recording();

    /** The completions with the cursor where the | is. */
    private Completions at(String... lines) {
        SourceAssist assist = new SourceAssist(AssistProject.of(null));
        assist.setCitrusAssist(citrus);
        List<String> text = new ArrayList<>(List.of(lines));
        int[] cursor = cursor(text);
        return SourceCompletions.at(assist, TEST, text, cursor[0], cursor[1], null);
    }

    /** Takes the | out of the lines, and gives its row and column. */
    private static int[] cursor(List<String> text) {
        for (int row = 0; row < text.size(); row++) {
            int col = text.get(row).indexOf('|');
            if (col >= 0) {
                text.set(row, text.get(row).substring(0, col) + text.get(row).substring(col + 1));
                return new int[] { row, col };
            }
        }
        throw new IllegalArgumentException("no cursor");
    }

    private static CompletionItem item(Completions c, String key) {
        return c.items().stream().filter(i -> i.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void aCitrusTestIsALanguageOfItsOwn() {
        assertThat(Language.of("test/orders.citrus.it.yaml")).isEqualTo(Language.CITRUS);
        assertThat(Language.of("orders.citrus-it.yml")).isEqualTo(Language.CITRUS);
        assertThat(Language.of("orders.camel.yaml")).isEqualTo(Language.YAML);
        assertThat(Language.of("citrus.yaml")).isEqualTo(Language.YAML);
    }

    @Test
    void noCompletionWithoutTheCitrusAssist() {
        // never the YAML DSL of Camel in a test
        SourceAssist assist = new SourceAssist(AssistProject.of(null));
        assertThat(SourceCompletions.at(assist, TEST, List.of("actions:", "  - "), 1, 4, null)).isNull();
    }

    @Test
    void theTopKeysOfATest() {
        Completions c = at("name: orders", "|", "actions:");
        assertThat(c.kind()).isEqualTo(Kind.YAML_KEY);
        assertThat(citrus.asked).containsExactly("keys  [name, actions]");
        assertThat(c.listItem()).isFalse();
        assertThat(c.title()).isEqualTo("Citrus test");
    }

    @Test
    void anActionStartsAnItem() {
        Completions c = at("name: orders", "actions:", "  - ec|");
        assertThat(citrus.asked).containsExactly("keys actions []");
        assertThat(c.prefix()).isEqualTo("ec");
        assertThat(c.listItem()).isTrue();
        assertThat(c.editFor(item(c, "echo")).text()).isEqualTo("  - echo:\n      ");

        // a blank line below the actions: the dash comes with the action
        citrus.asked.clear();
        Completions blank = at("actions:", "  - echo:", "      message: hi", "  |");
        assertThat(citrus.asked).containsExactly("keys actions []");
        assertThat(blank.listItem()).isTrue();
        assertThat(blank.editFor(item(blank, "http")).text()).isEqualTo("  - http:\n      ");
    }

    @Test
    void theKeysOfAnAction() {
        Completions c = at(
                "actions:",
                "  - http:",
                "      client: orders",
                "      |",
                "      server: other");
        assertThat(citrus.asked).containsExactly("keys actions/http [client, server]");
        assertThat(c.listItem()).isFalse();
        assertThat(c.title()).isEqualTo("http");
    }

    @Test
    void theSecondKeyOfAnItemIsNoNewItem() {
        Completions c = at("variables:", "  - name: id", "    |");
        assertThat(citrus.asked).containsExactly("keys variables [name]");
        assertThat(c.listItem()).isFalse();

        // the dash at the indent of its list
        citrus.asked.clear();
        Completions compact = at("variables:", "- name: id", "  |");
        assertThat(citrus.asked).containsExactly("keys variables [name]");
        assertThat(compact.listItem()).isFalse();
    }

    @Test
    void theActionsOfAContainer() {
        at(
                "actions:",
                "  - sequential:",
                "      actions:",
                "        - echo:",
                "            message: one",
                "        - |");
        assertThat(citrus.asked).containsExactly("keys actions/sequential/actions []");
    }

    @Test
    void theValueOfAKey() {
        Completions c = at(
                "actions:",
                "  - http:",
                "      client: orders",
                "      sendRequest:",
                "        POST:",
                "          method: |");
        assertThat(c.kind()).isEqualTo(Kind.YAML_VALUE);
        assertThat(citrus.asked).containsExactly("values actions/http/sendRequest/POST method");
        assertThat(c.editFor(item(c, "GET")).text()).isEqualTo("          method: GET");
    }

    @Test
    void aFunctionInAValue() {
        Completions c = at("      data: \"citrus:rand|\"");
        assertThat(c.kind()).isEqualTo(Kind.CITRUS_FUNCTION);
        assertThat(c.prefix()).isEqualTo("rand");
        assertThat(citrus.asked).containsExactly("functions");
        Edit edit = c.editFor(item(c, "randomNumber"));
        assertThat(edit.apply("      data: \"citrus:rand\"")).isEqualTo("      data: \"citrus:randomNumber()\"");
        // the cursor goes inside the parentheses
        assertThat(edit.start() + edit.caret()).isEqualTo("      data: \"citrus:randomNumber(".length());

        Edit none = c.editFor(item(c, "currentDate"));
        assertThat(none.caret()).isEqualTo("currentDate()".length());
    }

    @Test
    void aFunctionWithItsArgumentsKeepsThem() {
        Completions c = at("      data: \"citrus:rand|omNumber(5)\"");
        Edit edit = c.editFor(item(c, "randomNumber"));
        assertThat(edit.text()).isEqualTo("randomNumber");
        assertThat(edit.apply("      data: \"citrus:randomNumber(5)\"")).isEqualTo("      data: \"citrus:randomNumber(5)\"");
    }

    @Test
    void aMatcherInAnExpectedValue() {
        Completions c = at("          data: '{\"total\": \"@gre|\"}'");
        assertThat(c.kind()).isEqualTo(Kind.CITRUS_MATCHER);
        assertThat(c.prefix()).isEqualTo("gre");
        assertThat(citrus.asked).containsExactly("matchers");
        assertThat(c.editFor(item(c, "greaterThan")).apply("          data: '{\"total\": \"@gre\"}'"))
                .isEqualTo("          data: '{\"total\": \"@greaterThan()@\"}'");
        assertThat(c.editFor(item(c, "ignore")).apply("          data: '{\"total\": \"@gre\"}'"))
                .isEqualTo("          data: '{\"total\": \"@ignore@\"}'");
    }

    @Test
    void noMatcherAfterAMatcherOrInAMailAddress() {
        Completions closed = at("          data: \"@greaterThan(3)@|\"");
        assertThat(closed.kind()).isEqualTo(Kind.YAML_VALUE);
        Completions mail = at("          from: \"orders@|\"");
        assertThat(mail.kind()).isEqualTo(Kind.YAML_VALUE);
    }

    @Test
    void nothingInTheTextOfABlockScalar() {
        Completions c = at(
                "actions:",
                "  - send:",
                "      message:",
                "        body:",
                "          data: >",
                "            {\"id\": 1, |");
        assertThat(c).isNull();
        assertThat(citrus.asked).isEmpty();
        // a literal block scalar the same (| is no cursor here)
        List<String> literal = List.of("      data: |", "        {\"id\": 1, ");
        assertThat(CitrusYamlContext.at(literal, 1, 18)).isNull();
    }

    @Test
    void theQuickDocOfTheKeyOfALine() {
        List<String> lines = List.of("actions:", "  - http:", "      client: orders");
        assertThat(CitrusQuickDoc.forLine(citrus, lines, 1)).extracting(DocEntry::title)
                .containsExactly("actions http");
        assertThat(CitrusQuickDoc.forLine(citrus, lines, 2)).extracting(DocEntry::title)
                .containsExactly("actions/http client");
        assertThat(CitrusQuickDoc.forLine(citrus, List.of("# a comment"), 0)).isEmpty();
    }

    @Test
    void theQuickDocOfTheFunctionOrMatcherAtTheCursor() {
        List<String> lines = List.of("      data: \"citrus:randomNumber(5) is @greaterThan(3)@\"");
        assertThat(CitrusQuickDoc.at(citrus, lines, 0, lines.get(0).indexOf("Number")))
                .extracting(DocEntry::title).containsExactly("function randomNumber");
        assertThat(CitrusQuickDoc.at(citrus, lines, 0, lines.get(0).indexOf("@g")))
                .extracting(DocEntry::title).containsExactly("matcher greaterThan");
        // a view has no cursor: each of the line
        assertThat(CitrusQuickDoc.at(citrus, lines, 0, -1))
                .extracting(DocEntry::title).containsExactly("function randomNumber", "matcher greaterThan");
        assertThat(CitrusQuickDoc.at(citrus, lines, 0, 2)).isEmpty();
    }
}
