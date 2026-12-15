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

import org.apache.camel.dsl.jbang.assist.SourceCompletions.Completions;
import org.apache.camel.dsl.jbang.assist.SourceCompletions.Edit;
import org.apache.camel.dsl.jbang.assist.SourceCompletions.Kind;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The completions at a position of a file, for an editor such as camel edit (CAMEL-28276).
 */
class SourceCompletionsTest {

    private static SourceAssist assist;

    @BeforeAll
    static void assist() {
        assist = new SourceAssist(AssistProject.of(null));
    }

    /** The completions with the cursor where the | is. */
    private static Completions at(String fileName, String... lines) {
        for (int row = 0; row < lines.length; row++) {
            int col = lines[row].indexOf('|');
            if (col >= 0) {
                List<String> text = new ArrayList<>(List.of(lines));
                text.set(row, lines[row].substring(0, col) + lines[row].substring(col + 1));
                return SourceCompletions.at(assist, fileName, text, row, col, null);
            }
        }
        throw new IllegalArgumentException("no cursor");
    }

    private static CompletionItem item(Completions c, String key) {
        return c.matching().stream().filter(i -> i.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void theComponentOfAJavaEndpoint() {
        Completions c = at("MyRoute.java", "        from(\"tim|\")");
        assertThat(c.kind()).isEqualTo(Kind.COMPONENT);
        assertThat(c.prefix()).isEqualTo("tim");
        assertThat(c.start()).isEqualTo(14);
        assertThat(c.matching()).extracting(CompletionItem::key).contains("timer");
        assertThat(c.textFor(item(c, "timer"))).isEqualTo("timer:");
    }

    @Test
    void anOptionOfAJavaEndpoint() {
        Completions c = at("MyRoute.java", "        from(\"timer:tick?per|\")");
        assertThat(c.kind()).isEqualTo(Kind.OPTION);
        assertThat(c.matching()).extracting(CompletionItem::key).containsExactly("period");
        assertThat(c.textFor(item(c, "period"))).isEqualTo("period=");
    }

    @Test
    void theEqualsSignIsNotDoubled() {
        Completions c = at("MyRoute.java", "            .to(\"log:out?show|=true\")");
        assertThat(c.rest()).startsWith("=true");
        assertThat(c.textFor(item(c, "showAll"))).isEqualTo("showAll");
    }

    @Test
    void anOptionOfAYamlUriUnderFrom() {
        Completions c = at("route.camel.yaml",
                "- route:",
                "    from:",
                "      uri: timer:tick?fix|",
                "      steps:");
        assertThat(c.kind()).isEqualTo(Kind.OPTION);
        assertThat(c.matching()).extracting(CompletionItem::key).contains("fixedRate");
    }

    @Test
    void theValueOfAnOptionOfAnInlineYamlEndpoint() {
        Completions c = at("route.camel.yaml", "        - to: \"log:out?showAll=|\"");
        assertThat(c.kind()).isEqualTo(Kind.OPTION_VALUE);
        assertThat(c.matching()).extracting(CompletionItem::key).contains("true", "false");
        assertThat(c.textFor(item(c, "true"))).isEqualTo("true");
    }

    @Test
    void theComponentOfAnXmlEndpoint() {
        Completions c = at("routes.xml", "        <to uri=\"lo|\"/>");
        assertThat(c.kind()).isEqualTo(Kind.COMPONENT);
        assertThat(c.matching()).extracting(CompletionItem::key).contains("log");
    }

    @Test
    void theKeyAndValueOfAProperty() {
        Completions key = at("application.properties", "camel.main.na|");
        assertThat(key.kind()).isEqualTo(Kind.PROPERTY_KEY);
        assertThat(key.start()).isZero();
        assertThat(key.textFor(item(key, "camel.main.name"))).isEqualTo("camel.main.name=");

        Completions value = at("application.properties", "camel.main.durationMaxAction=|");
        assertThat(value.kind()).isEqualTo(Kind.PROPERTY_VALUE);
        assertThat(value.matching()).extracting(CompletionItem::key).contains("shutdown", "stop");
    }

    @Test
    void nothingOutsideAnEndpointOrInAComment() {
        assertThat(at("MyRoute.java", "        from(\"timer:tick\")|")).isNull();
        assertThat(at("route.camel.yaml", "    id: my|")).isNull();
        assertThat(at("application.properties", "# camel.main.na|")).isNull();
        assertThat(at("README.md", "camel|")).isNull();
    }

    @Test
    void theStepsOfAYamlRouteAreListItems() {
        Completions c = at("route.camel.yaml",
                "- route:",
                "    from:",
                "      uri: timer:tick",
                "      steps:",
                "        - |");
        assertThat(c.kind()).isEqualTo(Kind.YAML_KEY);
        assertThat(c.listItem()).isTrue();
        assertThat(c.items()).extracting(CompletionItem::key).contains("log", "setBody", "to");
        assertThat(c.editFor(item(c, "log")).text()).startsWith("        - log:");
    }

    @Test
    void theOptionsOfAYamlEndpointUnderItsParameters() {
        Completions c = at("route.camel.yaml",
                "- route:",
                "    from:",
                "      uri: timer:tick",
                "      steps:",
                "        - to:",
                "            uri: kafka:orders",
                "            parameters:",
                "              bro|");
        assertThat(c.kind()).isEqualTo(Kind.YAML_KEY);
        assertThat(c.title()).isEqualTo("kafka options");
        assertThat(c.matching()).extracting(CompletionItem::key).contains("brokers");
        assertThat(c.editFor(item(c, "brokers")).text()).isEqualTo("              brokers: ");
    }

    @Test
    void theComponentOfAYamlUri() {
        Completions c = at("route.camel.yaml",
                "- route:",
                "    from:",
                "      uri: timer:tick",
                "      steps:",
                "        - to:",
                "            uri: kaf|");
        assertThat(c.kind()).isEqualTo(Kind.YAML_VALUE);
        assertThat(c.title()).isEqualTo("Components");
        // the line is written again at its indent
        Edit edit = c.editFor(item(c, "kafka"));
        assertThat(edit.text()).isEqualTo("            uri: kafka");
        assertThat(edit.start()).isZero();
        assertThat(edit.caret()).isEqualTo(edit.text().length());
    }

    @Test
    void aYamlValueOfAListItemKeepsItsDash() {
        Completions c = at("route.camel.yaml",
                "- route:",
                "    from:",
                "      uri: timer:tick",
                "      steps:",
                "        - to: kaf|");
        assertThat(c.kind()).isEqualTo(Kind.YAML_VALUE);
        assertThat(c.editFor(item(c, "kafka")).text()).startsWith("        - to: kafka");
    }

    @Test
    void aSimpleFunctionThenTheHeaderNames() {
        Completions c = at("route.camel.yaml",
                "- route:",
                "    from:",
                "      uri: timer:tick",
                "      steps:",
                "        - setBody:",
                "            simple: \"${heade|\"");
        assertThat(c.kind()).isEqualTo(Kind.SIMPLE);
        assertThat(c.title()).isEqualTo("Simple functions");
        // a function that ends with a dot (header.) opens the names after it next
        CompletionItem stem = c.matching().stream().filter(i -> i.insertText().endsWith(".")).findFirst().orElseThrow();
        assertThat(c.editFor(stem).reopen()).isTrue();
    }

    @Test
    void aMethodOfTheJavaRouteChain() {
        Completions c = at("MyRoute.java",
                "public class MyRoute extends RouteBuilder {",
                "    public void configure() {",
                "        from(\"timer:tick\")",
                "            .lo|",
                "    }",
                "}");
        assertThat(c.kind()).isEqualTo(Kind.JAVA);
        assertThat(c.title()).isEqualTo("Java DSL");
        Edit edit = c.editFor(item(c, "log"));
        assertThat(edit.text()).startsWith("log(");
        // the cursor inside the parentheses
        assertThat(edit.caret()).isLessThan(edit.text().length());
        assertThat(edit.apply("            .lo")).startsWith("            .log(");
    }

    @Test
    void anElementOfAnXmlRoute() {
        Completions c = at("routes.xml",
                "<routes xmlns=\"http://camel.apache.org/schema/xml-io\">",
                "    <route>",
                "        <from uri=\"timer:tick\"/>",
                "        <|",
                "    </route>",
                "</routes>");
        assertThat(c.kind()).isEqualTo(Kind.XML);
        assertThat(c.matching()).extracting(CompletionItem::key).contains("to", "log");
    }
}
