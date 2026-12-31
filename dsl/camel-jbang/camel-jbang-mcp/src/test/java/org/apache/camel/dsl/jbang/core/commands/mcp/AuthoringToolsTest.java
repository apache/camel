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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.MetaField;
import io.quarkiverse.mcp.server.Roots;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import org.apache.camel.dsl.jbang.assist.KameletDefinitions;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolDescriptor;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolExecutionException;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The shared authoring tools as camel-jbang-mcp exposes them (CAMEL-24695): one thin wrapper per registry tool, with
 * the same name and the annotations the access filter reads, so an agent gets the same Camel as through the TUI.
 */
class AuthoringToolsTest {

    private final AuthoringTools tools = new AuthoringTools();

    @Test
    void everySharedToolHasAWrapperWithMatchingHints() {
        List<String> wrapped = new ArrayList<>();
        for (Method m : AuthoringTools.class.getMethods()) {
            Tool tool = m.getAnnotation(Tool.class);
            if (tool == null) {
                continue;
            }
            ToolDescriptor td = ToolRegistry.findTool(m.getName());
            assertThat(td).as(m.getName() + " is in the shared registry").isNotNull();
            assertThat(tool.annotations().readOnlyHint()).as(m.getName() + " readOnlyHint").isEqualTo(td.isReadOnly());
            assertThat(tool.annotations().destructiveHint()).as(m.getName() + " destructiveHint")
                    .isEqualTo(td.isDestructive());
            wrapped.add(m.getName());
        }
        List<String> shared = ToolRegistry.authoringTools().stream().map(ToolDescriptor::name).toList();
        assertThat(wrapped).containsExactlyInAnyOrderElementsOf(shared);
    }

    @Test
    void catalogDocAnswersWithOptionsAndUriRules() {
        JsonObject timer
                = tools.camel_catalog_doc(null, "timer", null, "component", null, null, null, null, null, null, null);
        assertThat(timer.getString("kind")).isEqualTo("component");
        assertThat(timer.getString("uriSyntax")).contains("(timerName) go in the path");
        assertThat(timer.getInteger("matchedOptions")).isGreaterThan(5);
        JsonObject check
                = tools.camel_catalog_doc(null, null, "timer:tick?periodd=5s", null, null, null, null, null, null, null,
                        null);
        assertThat(check.getBoolean("valid")).isFalse();
        assertThat(List.copyOf(check.getCollection("problems")).get(0).toString()).contains("periodd");
        // a lookup that finds nothing answers with an error field and suggestions, as the TUI does, not an exception
        assertThat(tools.camel_catalog_doc(null, null, null, null, null, null, null, null, null, null, null)
                .getString("error"))
                .contains("required");
        JsonObject mqtt
                = tools.camel_catalog_doc(null, "mqtt", null, "component", null, null, null, null, null, null, null);
        assertThat(mqtt.getString("error")).contains("mqtt");
        assertThat(List.copyOf(mqtt.getCollection("suggestions")).toString()).contains("paho-mqtt5");
    }

    @Test
    void filesAreReadAndWrittenInTheGivenDirectory(@TempDir Path dir) throws Exception {
        String route = "- route:\n    from:\n      uri: timer:tick\n      steps:\n        - log:\n            message: hi\n";
        JsonObject written = tools.camel_write_file(null, null, dir.toString(), "demo.camel.yaml", route, null);
        assertThat(written.getString("status")).isEqualTo("created");
        assertThat(Files.readString(dir.resolve("demo.camel.yaml"), StandardCharsets.UTF_8)).isEqualTo(route);

        JsonObject invalid = tools.camel_write_file(null, null, dir.toString(), "demo.camel.yaml",
                route.replace("message", "mesage"), null);
        assertThat(invalid.getString("status")).isEqualTo("invalid");
        assertThat(Files.readString(dir.resolve("demo.camel.yaml"), StandardCharsets.UTF_8)).isEqualTo(route);

        JsonObject listed = tools.camel_get_files(null, dir.toString(), null, null, null);
        assertThat(listed.getInteger("totalFiles")).isEqualTo(1);
        assertThat(tools.camel_get_files(null, dir.toString(), "demo.camel.yaml", null, null).getString("content"))
                .isEqualTo(route);
        assertThat(tools.camel_validate_source(null, null, dir.toString(), "demo.camel.yaml", null, null, null)
                .getBoolean("valid"))
                .isTrue();
        assertThatThrownBy(() -> tools.camel_get_files(null, null, null, null, null))
                .isInstanceOf(ToolCallException.class).hasMessageContaining("directory is required");
    }

    /** CAMEL-28346: the Kamelet tools are camel_catalog_find and camel_catalog_doc. */
    @Test
    void kameletsAreFoundByTypeAndDocumented() {
        KameletDefinitions.setTestCatalog(Map.of(
                "a-source", new KameletDefinitions.Definition("a-source", "source", null, "A", "test", List.of()),
                "b-sink", new KameletDefinitions.Definition("b-sink", "sink", null, "B", "test", List.of())));
        try {
            JsonObject found = tools.camel_catalog_find(null, null, "kamelet", "sink", 5, null);
            assertThat(found.toJson()).contains("b-sink").doesNotContain("a-source");
            JsonObject missing = tools.camel_catalog_doc(null, "no-such-sink", null, "kamelet", null, null, null, null, null,
                    null, null);
            assertThat(missing.getString("kameletsVersion")).isEqualTo(KameletDefinitions.catalogVersion(null));
        } finally {
            KameletDefinitions.setTestCatalog(null);
        }
    }

    @Test
    void aReplaceOfOnlyWhitespaceIsKept(@TempDir Path dir) throws Exception {
        // a blank replace was left out of the call, and the text was deleted instead (CAMEL-26932)
        Files.writeString(dir.resolve("application.properties"), "greeting=hello TODO world\n", StandardCharsets.UTF_8);

        JsonObject edited = tools.camel_edit_file(null, null, dir.toString(), "application.properties", "TODO", " ", null,
                null);

        assertThat(edited.getString("status")).as(edited.toJson()).isEqualTo("edited");
        assertThat(Files.readString(dir.resolve("application.properties"), StandardCharsets.UTF_8))
                .isEqualTo("greeting=hello   world\n");
    }

    /** CAMEL-25501: several places of one file in one call, written once. */
    @Test
    void severalEditsOfOneFileAreWrittenOnce(@TempDir Path dir) throws Exception {
        String route = "- route:\n    from:\n      uri: timer:tick\n      steps:\n        - log:\n            message: hi\n"
                       + "        - log:\n            message: bye\n";
        Files.writeString(dir.resolve("demo.camel.yaml"), route, StandardCharsets.UTF_8);

        JsonObject edited = tools.camel_edit_file(null, null, dir.toString(), "demo.camel.yaml", null, null,
                List.of(new AuthoringTools.FileEdit("message: hi", "message: hello"),
                        new AuthoringTools.FileEdit("message: bye", "message: goodbye")),
                null);

        assertThat(edited.getString("status")).isEqualTo("edited");
        assertThat(edited.getInteger("edits")).isEqualTo(2);
        assertThat(Files.readString(dir.resolve("demo.camel.yaml"), StandardCharsets.UTF_8))
                .contains("message: hello").contains("message: goodbye");
    }

    /**
     * A model ran its Citrus test with camel_run, and camel run started an integration with no routes
     * (test-citrus-orders of the benchmark): nothing is started, and the error says to run it with camel test run.
     */
    @Test
    void camelRunOfACitrusTestSaysToRunItWithCamelTestRun(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("test"));
        Files.writeString(dir.resolve("test/orders.citrus.it.yaml"), "name: orders-test\nactions: []\n");

        assertThatThrownBy(() -> tools.camel_run(dir.toString(), "test/orders.citrus.it.yaml", "orders-test", null, null, null))
                .isInstanceOf(ToolCallException.class)
                .satisfies(e -> {
                    JsonObject answer = Jsoner.deserialize(e.getMessage(), new JsonObject());
                    assertThat(answer.getString("status")).isEqualTo("failed");
                    assertThat(answer.getString("error")).isEqualTo("test/orders.citrus.it.yaml is a Citrus test, not a"
                                                                    + " route: run it with camel test run"
                                                                    + " test/orders.citrus.it.yaml in the project"
                                                                    + " directory, or with camel_test_run");
                    // no camel run command was started
                    assertThat(answer.containsKey("command")).isFalse();
                });
    }

    @Test
    void anUnknownIntegrationNameIsAnError(@TempDir Path home) {
        // a home of its own: the log tool looks for the previous run of an integration that is not running
        Path previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
        try {
            assertThatThrownBy(
                    () -> tools.camel_eval_expression(null, "${body}", null, "camel", "no-such-app-xyz-1", null, null, null,
                            null, null))
                    .isInstanceOf(ToolCallException.class).hasMessageContaining("no-such-app-xyz-1");
            assertThatThrownBy(() -> tools.camel_get_log("no-such-app-xyz-1", null, null, null, null, null))
                    .isInstanceOf(ToolCallException.class).hasMessageContaining("no-such-app-xyz-1");
        } finally {
            CommandLineHelper.useHomeDir(previousHome.toString());
        }
    }

    /**
     * CAMEL-26400: the headers, variables, predicate and resultType of camel_eval_expression reach the shared tool; a
     * client sends headers as a JSON object (the schema takes any JSON) or as key=value lines.
     */
    /**
     * CAMEL-24908: a data format tried on a sample body, its options as a JSON object; the output comes with its class
     * and shape.
     */
    @Test
    void evalDataformatTakesTheDirectionAndOptions(@TempDir Path home) {
        // a home of its own: without a name the tool picks the only running integration of the machine
        Path previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
        try {
            JsonObject rows = tools.camel_eval_dataformat(null, "json", "[{\"sku\":\"MUG\"}]", null, null, null);
            assertThat(rows.getString("status")).isEqualTo("ok");
            assertThat(rows.getString("outputShape")).isEqualTo("a List of 1 element, a Map of 1 key: sku");

            JsonObject text = tools.camel_eval_dataformat(null, "json", "{\"a\":1}", "marshal",
                    Map.of("prettyPrint", true), null);
            assertThat(text.getString("status")).isEqualTo("ok");
            assertThat(text.getString("output")).isEqualTo("{\n  \"a\" : 1\n}");

            assertThatThrownBy(() -> tools.camel_eval_dataformat(null, "json", "{}", "sideways", null, null))
                    .isInstanceOf(ToolCallException.class).hasMessageContaining("marshal or unmarshal");
        } finally {
            CommandLineHelper.useHomeDir(previousHome.toString());
        }
    }

    @Test
    void evalTakesHeadersVariablesPredicateAndResultType(@TempDir Path home) {
        // a home of its own: without a name the tool picks the only running integration of the machine
        Path previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
        try {
            JsonObject values = tools.camel_eval_expression(null, "${header.foo}-${variable.bar}", null, null, null,
                    Map.of("foo", "x"), "bar=y", null, null, null);
            assertThat(values.getString("status")).isEqualTo("ok");
            assertThat(values.getString("result")).isEqualTo("x-y");

            JsonObject typed = tools.camel_eval_expression(null, "${body}", null, "0042", null, null, null, null,
                    "java.lang.Integer", null);
            assertThat(typed.getString("result")).isEqualTo("42");
            assertThat(typed.getString("resultType")).isEqualTo("java.lang.Integer");

            JsonObject predicate
                    = tools.camel_eval_expression(null, "true", "constant", null, null, null, null, true, null, null);
            assertThat(predicate.getBoolean("predicate")).isTrue();
            assertThat(predicate.getString("result")).isEqualTo("true");

            // CAMEL-28604: the options of the language as a route sets them, as a JSON object
            JsonObject options = tools.camel_eval_expression(null, "/o:order/o:id/text()", "xpath",
                    "<order xmlns=\"urn:acme:order\"><id>7</id></order>", null, null, null, null, null,
                    Map.of("namespace", Map.of("o", "urn:acme:order")));
            assertThat(options.getString("status")).isEqualTo("ok");
            assertThat(options.getString("result")).isEqualTo("7");

            assertThatThrownBy(() -> tools.camel_eval_expression(null, "${header.foo}", null, null, null, "foo", null, null,
                    null, null)).isInstanceOf(ToolCallException.class).hasMessageContaining("key=value");

            // a JSON object is not a string argument, which the security interceptor checks: its JSON is held to the
            // same length limit
            Map<String, Object> large = Map.of("foo", "x".repeat(McpSecurityConfig.DEFAULT_MAX_ARGUMENT_LENGTH));
            assertThatThrownBy(() -> tools.camel_eval_expression(null, "${header.foo}", null, null, null, large, null, null,
                    null, null)).isInstanceOf(ToolCallException.class)
                    .hasMessageStartingWith("Argument 'headers' is ")
                    .hasMessageContaining(" characters long as JSON, over the limit of "
                                          + McpSecurityConfig.DEFAULT_MAX_ARGUMENT_LENGTH + "; nothing was done");
        } finally {
            CommandLineHelper.useHomeDir(previousHome.toString());
        }
    }

    @Test
    void aJsonObjectArgumentIsPassedOnAsItsJson() {
        assertThat(AuthoringTools.jsonText(null)).isNull();
        assertThat(AuthoringTools.jsonText("a=b")).isEqualTo("a=b");
        assertThat(AuthoringTools.jsonText(Map.of("rows", List.of(Map.of("total", 3)))))
                .isEqualTo("{\"rows\":[{\"total\":3}]}");
    }

    @Test
    void everyArgumentIsRequiredExactlyWhenTheSharedDescriptorSaysSo() {
        // the Quarkus server rejects a call that omits an argument declared required, so an optional argument with a
        // documented default ("omitted lists the files", "default: the only one running") must not be required here
        for (Method m : AuthoringTools.class.getMethods()) {
            if (m.getAnnotation(Tool.class) == null) {
                continue;
            }
            ToolDescriptor td = ToolRegistry.findTool(m.getName());
            List<ToolDescriptor.Param> params = td.params();
            // the connection and the roots are injected by the server, not arguments of the tool
            Parameter[] args = Arrays.stream(m.getParameters())
                    .filter(p -> p.getType() != McpConnection.class && p.getType() != Roots.class)
                    .toArray(Parameter[]::new);
            assertThat(args).as(m.getName() + " has one argument per descriptor parameter").hasSize(params.size());
            for (int i = 0; i < args.length; i++) {
                ToolArg arg = args[i].getAnnotation(ToolArg.class);
                assertThat(arg).as(m.getName() + " argument " + i).isNotNull();
                assertThat(arg.required()).as(m.getName() + " argument '" + params.get(i).name() + "' required")
                        .isEqualTo(params.get(i).required());
            }
        }
    }

    @Test
    void theListingMarksAToolDeterministicExactlyWhenTheSharedDescriptorSaysSo() {
        for (Class<?> type : List.of(AuthoringTools.class)) {
            for (Method m : type.getMethods()) {
                ToolDescriptor td = m.getAnnotation(Tool.class) != null ? ToolRegistry.findTool(m.getName()) : null;
                if (td == null) {
                    continue;
                }
                MetaField meta = m.getAnnotation(MetaField.class);
                boolean marked = meta != null && "camel.apache.org/".equals(meta.prefix())
                        && "deterministic".equals(meta.name()) && "true".equals(meta.value());
                assertThat(marked).as(m.getName() + " marked deterministic").isEqualTo(td.isDeterministic());
                // a tool that is deterministic for some arguments (camel_validate_source with content, an evaluation)
                // counts too
                boolean connected = Arrays.stream(m.getParameterTypes()).anyMatch(t -> t == McpConnection.class);
                // the write tools get it too: a write starts the count of catalog reads in a row again
                boolean writes = m.getName().equals("camel_write_file") || m.getName().equals("camel_edit_file");
                assertThat(connected).as(m.getName() + " gets the connection to count its repeats")
                        .isEqualTo(td.isDeterministicForSomeCalls() || writes);
            }
        }
    }

    @Test
    void manyDifferentCatalogReadsInARowGetANoteToWriteUntilAWrite(@TempDir Path dir) {
        // qwen4 night (Dec 2026): one doc section after another, each call a little different, never a write
        AuthoringTools counted = new AuthoringTools();
        counted.repeatedCalls = new RepeatedCallSessions();
        McpConnection agent = connection("agent-1");
        String[] names = { "timer", "log", "file", "kafka", "jms", "sql", "rest", "http", "direct" };
        for (String name : names) {
            JsonObject doc = counted.camel_catalog_doc(agent, name, null, null, null, null, null, null, null, null, null);
            assertThat(doc.get("nextStep")).as(name).isNull();
        }
        JsonObject tenth = counted.camel_catalog_doc(agent, "seda", null, null, null, null, null, null, null, null, null);
        assertThat(tenth.getString("nextStep")).startsWith("You have read 10 catalog answers in a row")
                .contains("camel_write_file");
        // another connection has its own count
        assertThat(counted.camel_catalog_doc(connection("agent-2"), "seda", null, null, null, null, null, null, null,
                null, null).get("nextStep")).isNull();

        counted.camel_write_file(agent, null, dir.toString(), "application.properties", "a=b\n", null);
        assertThat(counted.camel_catalog_doc(agent, "timer", null, null, null, null, null, null, null, null, null)
                .get("nextStep")).as("counted from zero after the write").isNull();
    }

    @Test
    void aThirdIdenticalCatalogMissGetsTheSuggestionsNotTheWriteHint() {
        // CAMEL-26932: a miss is answered as data, so it still counts; its note says what to ask instead
        AuthoringTools counted = new AuthoringTools();
        counted.repeatedCalls = new RepeatedCallSessions();
        McpConnection agent = connection("agent-1");

        JsonObject first
                = counted.camel_catalog_doc(agent, "kafak", null, null, null, null, null, null, null, null, null);
        counted.camel_catalog_doc(agent, "kafak", null, null, null, null, null, null, null, null, null);
        JsonObject third
                = counted.camel_catalog_doc(agent, "kafak", null, null, null, null, null, null, null, null, null);

        assertThat(first.getString("error")).contains("kafak");
        assertThat(third.getBoolean("repeated")).isTrue();
        assertThat(third.getString("note")).startsWith("The answer was: Artifact not found: kafak.")
                .contains("Use one of the suggestions instead: kafka.")
                .doesNotContain("camel_write_file");
    }

    @Test
    void aFourthIdenticalCatalogCallOfAConnectionIsAToolError() {
        // a note that is the same text each time did not stop a small model (qwen4, Dec 2026): from the fourth
        // identical catalog read, the answer is a tool error, which looks different from every answer before it
        AuthoringTools counted = new AuthoringTools();
        counted.repeatedCalls = new RepeatedCallSessions();
        McpConnection agent = connection("agent-1");
        for (int i = 0; i < 3; i++) {
            counted.camel_catalog_doc(agent, "sql", null, null, null, null, null, null, null, null, null);
        }

        assertThatThrownBy(
                () -> counted.camel_catalog_doc(agent, "sql", null, null, null, null, null, null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageStartingWith("Not answered again: you asked camel_catalog_doc this 4 times")
                .hasMessageContaining("Your next call should be camel_write_file or camel_edit_file");
        // another question is answered in full
        assertThat(counted.camel_catalog_doc(agent, "timer", null, null, null, null, null, null, null, null, null)
                .get("repeated")).isNull();
    }

    @Test
    void aThirdIdenticalCatalogCallOfAConnectionGetsAShortNote() {
        AuthoringTools counted = new AuthoringTools();
        counted.repeatedCalls = new RepeatedCallSessions();
        McpConnection agent = connection("agent-1");

        JsonObject first = counted.camel_catalog_doc(agent, "sql", null, null, null, null, null, null, null, null, null);
        JsonObject second = counted.camel_catalog_doc(agent, "sql", null, null, null, null, null, null, null, null, null);
        JsonObject third = counted.camel_catalog_doc(agent, "sql", null, null, null, null, null, null, null, null, null);

        assertThat(first.get("repeated")).isNull();
        assertThat(second).isEqualTo(first);
        assertThat(third.getBoolean("repeated")).isTrue();
        assertThat(third.getInteger("timesAsked")).isEqualTo(3);
        assertThat(third.getString("tool")).isEqualTo("camel_catalog_doc");
        // the next step first, then the fact (CAMEL-26875)
        assertThat(third.getString("note")).startsWith("Go on with the options the earlier answer gave")
                .contains("You asked this 3 times now");
        assertThat(third.toJson().length()).isLessThan(first.toJson().length() / 4);

        // another question, or another connection, is answered in full
        assertThat(counted.camel_catalog_doc(agent, "timer", null, null, null, null, null, null, null, null, null)
                .get("repeated")).isNull();
        assertThat(counted
                .camel_catalog_doc(connection("agent-2"), "sql", null, null, null, null, null, null, null, null, null)
                .get("repeated")).isNull();
    }

    /** CAMEL-25371: validating the same content again is a repeat, also over the camel mcp server. */
    @Test
    void aThirdIdenticalValidationOfTheSameContentGetsAShortNote() {
        AuthoringTools counted = new AuthoringTools();
        counted.repeatedCalls = new RepeatedCallSessions();
        McpConnection agent = connection("agent-1");
        String content = "- from:\n    uri: timer:x\n    steps:\n      - to: log:x\n";

        JsonObject first = counted.camel_validate_source(agent, null, null, "route.camel.yaml", content, null, null);
        JsonObject second = counted.camel_validate_source(agent, null, null, "route.camel.yaml", content, null, null);
        JsonObject third = counted.camel_validate_source(agent, null, null, "route.camel.yaml", content, null, null);

        assertThat(first.get("repeated")).isNull();
        assertThat(second.get("repeated")).isNull();
        assertThat(third.getBoolean("repeated")).isTrue();
        assertThat(third.getString("tool")).isEqualTo("camel_validate_source");
        assertThat(third.getString("note")).startsWith("Change the line the error names");
        // changed content is a new question
        assertThat(counted.camel_validate_source(agent, null, null, "route.camel.yaml", content + "\n", null, null)
                .get("repeated")).isNull();
    }

    /** r28 connect-stock-api step 2: one evaluation 9 times with the same arguments, up to the call limit. */
    @Test
    void aThirdIdenticalEvaluationOfAConnectionGetsAShortNote(@TempDir Path home) {
        // a home of its own: without a name the tool picks the only running integration of the machine
        Path previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
        try {
            AuthoringTools counted = new AuthoringTools();
            counted.repeatedCalls = new RepeatedCallSessions();
            McpConnection agent = connection("agent-1");
            for (int i = 0; i < 2; i++) {
                assertThat(counted.camel_eval_expression(agent, "${body.length()}", null, "[1, 2]", null, null, null, null,
                        null, null).getString("result")).isEqualTo("6");
            }
            JsonObject third = counted.camel_eval_expression(agent, "${body.length()}", null, "[1, 2]", null, null, null,
                    null, null, null);
            assertThat(third.getBoolean("repeated")).isTrue();
            assertThat(third.getString("tool")).isEqualTo("camel_eval_expression");
            assertThat(third.getString("note")).startsWith("Change the expression or the message");
            // a random value is asked again for a new one
            for (int i = 0; i < 3; i++) {
                assertThat(
                        counted.camel_eval_expression(agent, "${random(1,10)}", null, null, null, null, null, null, null, null)
                                .get("repeated"))
                        .isNull();
            }
        } finally {
            CommandLineHelper.useHomeDir(previousHome.toString());
        }
    }

    /**
     * CAMEL-28804, q4s night (Dec 2026): an evaluation that failed the same way 17 times was answered in full each
     * time. A failure that is the answer to the arguments gets the note on the third identical call, and the fourth is
     * refused; a failure to reach an integration is not counted.
     */
    @Test
    void aFourthIdenticalFailingEvaluationIsAToolError(@TempDir Path home) {
        // a home of its own: without a name the tool picks the only running integration of the machine
        Path previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
        try {
            AuthoringTools counted = new AuthoringTools();
            counted.repeatedCalls = new RepeatedCallSessions();
            McpConnection agent = connection("agent-1");
            String csv = "PAY001,ORD001,Alice,not-a-number,EUR";
            for (int i = 0; i < 2; i++) {
                JsonObject failed = counted.camel_eval_expression(agent, "${body[amount]}", null, csv, null, null, null,
                        null, null, null);
                assertThat(failed.getString("status")).isEqualTo("error");
                assertThat(failed.getString("note")).contains("the body is CSV text");
            }
            JsonObject third = counted.camel_eval_expression(agent, "${body[amount]}", null, csv, null, null, null, null,
                    null, null);
            assertThat(third.getBoolean("repeated")).isTrue();
            assertThat(third.getString("note")).startsWith("The answer was: ");
            assertThatThrownBy(() -> counted.camel_eval_expression(agent, "${body[amount]}", null, csv, null, null, null,
                    null, null, null))
                    .isInstanceOf(ToolCallException.class)
                    .hasMessageStartingWith("Not answered again: you asked camel_eval_expression this 4 times");

            // an integration that is not running is no answer to the arguments: each call is answered
            for (int i = 0; i < 4; i++) {
                assertThatThrownBy(() -> counted.camel_eval_expression(agent, "${body}", null, "x", "no-such-app-xyz-2",
                        null, null, null, null, null))
                        .isInstanceOf(ToolCallException.class).hasMessageContaining("no-such-app-xyz-2");
            }
        } finally {
            CommandLineHelper.useHomeDir(previousHome.toString());
        }
    }

    @Test
    void onlyAFailureThatIsTheAnswerToTheArgumentsCounts() {
        assertThat(AuthoringTools.isSameEachTime(
                new ToolCallException("fails", new ToolExecutionException("fails", true)))).isTrue();
        assertThat(AuthoringTools.isSameEachTime(
                new ToolCallException("no answer", new ToolExecutionException("no answer")))).isFalse();
        assertThat(AuthoringTools.isSameEachTime(new ToolCallException("other"))).isFalse();
    }

    private static McpConnection connection(String id) {
        return (McpConnection) Proxy.newProxyInstance(McpConnection.class.getClassLoader(),
                new Class<?>[] { McpConnection.class }, (proxy, method, args) -> "id".equals(method.getName()) ? id : null);
    }

    @Test
    void inlineYamlValidationPassesItsFileName() {
        String content = "- from:\n    uri: timer:inline\n    steps:\n      - to: log:inline\n";

        JsonObject result = tools.camel_validate_source(
                connection("inline-yaml-with-file"), null, null, "routes.camel.yaml", content, null, null);

        assertThat(result.getBoolean("valid")).isTrue();
    }

    @Test
    void recipesShareTheCatalogSampleMcpWrapper() {
        JsonObject index = tools.camel_catalog_sample(null, null, null, 10, null);
        assertThat(index.getString("result")).contains("# Pattern recipes");

        JsonObject detail = tools.camel_catalog_sample(null, "recipe:idempotent-consumer", null, 10, null);
        assertThat(detail.getString("result")).contains("# Idempotent Consumer", "## Route", "## Next steps");

        JsonObject sample = tools.camel_catalog_sample(null, "idempotentConsumer", null, 1, null);
        assertThat(sample.getString("recipeHint")).contains("idempotent-consumer");
    }

    @Test
    void blankArgumentsAreLeftOutSoTheToolDefaultApplies() {
        Map<String, String> args = AuthoringTools.args("name", "timer", "kind", "", "limit", 3, "dev", true, "x", null);
        assertThat(args).containsExactly(Map.entry("name", "timer"), Map.entry("limit", "3"), Map.entry("dev", "true"));
        // a blank kind means auto-detect, not "a kind called nothing"
        assertThat(tools.camel_catalog_doc(null, "timer", "", "", null, null, null, "", "period", null, null)
                .getString("kind"))
                .isEqualTo("component");
        assertThat(tools.camel_catalog_find(null, "mqtt", "", "", null, "").getInteger("count")).isGreaterThan(0);
    }
}
