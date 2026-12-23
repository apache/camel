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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.console.DevConsole;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.console.EvalLanguageDevConsole;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The expression tools evaluate in the selected integration: it gets the expression and the body as they are, as the
 * eval action of the CLI connector reads them (it does not unescape them), here answered by the eval-language dev
 * console of a Camel context of the test.
 */
class EvalInTheIntegrationTest {

    private static final long PID = 4711L;

    @TempDir
    Path home;

    private Path previousHome;
    private DefaultCamelContext context;
    private EvalLanguageDevConsole console;
    private FakeIntegration integration;

    @BeforeEach
    void start() throws Exception {
        previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
        Files.createDirectories(CommandLineHelper.getCamelDir());
        context = new DefaultCamelContext();
        context.start();
        console = new EvalLanguageDevConsole();
        console.setCamelContext(context);
        console.start();
        integration = new FakeIntegration(PID, this::eval);
    }

    @AfterEach
    void stop() throws Exception {
        integration.close();
        context.close();
        CommandLineHelper.useHomeDir(previousHome.toString());
    }

    @Test
    void anExpressionWithQuotesAndSlashes() {
        JsonObject result = ExpressionEvaluator.evaluate(ctx(), "simple", "${body} contains \"/\"", "orders/1");

        assertThat(result.getString("evaluatedIn")).startsWith("the running integration");
        assertThat(result.getString("status")).isEqualTo("ok");
        assertThat(result.get("result")).isEqualTo("true");
    }

    @Test
    void aBodyWithQuotes() {
        JsonObject result = ExpressionEvaluator.evaluate(ctx(), "simple", "${body}", "{\"id\":1}");

        assertThat(result.getString("status")).isEqualTo("ok");
        assertThat(result.getString("result")).isEqualTo("{\"id\":1}");
    }

    @Test
    void aNullValueOfTheIntegrationIsSaidToBeNull() {
        JsonObject result = ExpressionEvaluator.evaluate(ctx(), "simple", "${header.missing}", null);

        assertThat(result.getString("status")).isEqualTo("ok");
        assertThat(result.get("result")).isNull();
        assertThat(result.getBoolean("nullResult")).isTrue();
        assertThat(result.getString("note")).startsWith("evaluated to null: the header missing is not set");
    }

    /**
     * The integration evaluates with empty text as the body when none is passed, as the local context does: the error
     * of a language that reads its document from the body names it (CAMEL-26411).
     */
    @Test
    void aLanguageThatReadsTheBodyFailsWithTheNoteWhenNoneIsPassed() throws Exception {
        try (FakeIntegration failing = new FakeIntegration(
                PID + 1, root -> Map.of("status", "failed", "exception",
                        Map.of("message", "java.lang.IllegalArgumentException: json string can not be null or empty")))) {
            ToolContext ctx = new ToolContext();
            ctx.selectProcess(PID + 1);

            assertThatThrownBy(() -> ExpressionEvaluator.evaluate(ctx, "jsonpath", "$.lines", null))
                    .isInstanceOf(ToolExecutionException.class)
                    .hasMessage("java.lang.IllegalArgumentException: json string can not be null or empty; no body was"
                                + " passed: jsonpath reads the JSON of the message body, so this was evaluated on empty"
                                + " text; pass the JSON as body");
        }
    }

    @Test
    void anElvisWithoutItsSpacesInTheIntegration() {
        // CAMEL-26401: answered ok and without a result, which a model took for a form that works
        JsonObject result = ExpressionEvaluator.evaluate(ctx(), "simple", "${header.missing ?:10}", null);

        assertThat(result.getString("status")).isEqualTo("ok");
        assertThat(result.getBoolean("nullResult")).isTrue();
        assertThat(result.getString("note")).startsWith("`${header.missing ?:10}` reads a header named 'missing ?:10'")
                .contains("goes after the function: `${header.missing} ?: 10`");
    }

    @Test
    void theElvisInsideThePlaceholderInAnIntegrationOfAnOlderCamel() throws Exception {
        // the status of the integration says its version; the one of the test reads the form, Camel 4.22 refuses it
        Files.writeString(CommandLineHelper.getCamelDir().resolve(PID + "-status.json"),
                "{\"context\":{\"version\":\"4.22.1\"}}");
        JsonObject result = ExpressionEvaluator.evaluate(ctx(), "simple", "${header.missing ?: 10}", null);

        assertThat(result.getString("note")).contains("needs Camel 4.24 or later")
                .contains("(here Camel 4.22.1)")
                .endsWith("write it after the function: `${header.missing} ?: 10`");

        Files.writeString(CommandLineHelper.getCamelDir().resolve(PID + "-status.json"),
                "{\"context\":{\"version\":\"4.24.0\"}}");
        JsonObject current = ExpressionEvaluator.evaluate(ctx(), "simple", "${header.missing ?: 10}", null);
        assertThat(current.getString("result")).isEqualTo("10");
        assertThat(current.get("note")).isNull();
    }

    @Test
    void theEvalToolOfCamelAsk() throws Exception {
        // an expression (not a predicate): the text with its quotes and slash
        Object answer = ToolRegistry.execute("camel_eval_expression", ctx(),
                Map.of("language", "simple", "expression", "\"a/b\""));

        JsonObject json = (JsonObject) Jsoner.deserialize(answer.toString());
        assertThat(json.getString("evaluatedIn")).startsWith("the running integration");
        assertThat(json.getString("status")).isEqualTo("ok");
        assertThat(json.getString("result")).isEqualTo("\"a/b\"");
    }

    /** CAMEL-26400: the headers, variables, predicate and resultType of the call go to the eval action. */
    @Test
    void theHeadersVariablesPredicateAndResultTypeGoToTheAction() {
        JsonObject result = ExpressionEvaluator.evaluate(ctx(), new ExpressionEvaluator.Request(
                "simple",
                "${header.foo}-${variable.bar}", null, Map.of("foo", "x"), Map.of("bar", "y"), null, null));

        assertThat(result.getString("status")).isEqualTo("ok");
        assertThat(result.getString("result")).isEqualTo("x-y");
        JsonObject action = integration.lastAction();
        Collection<JsonObject> headers = action.getCollection("headers");
        assertThat(headers).containsExactly(keyValue("foo", "x"));
        Collection<JsonObject> variables = action.getCollection("variables");
        assertThat(variables).containsExactly(keyValue("bar", "y"));
        assertThat(action.getString("predicate")).isEqualTo("false");
        assertThat(action.get("resultType")).isNull();

        JsonObject typed = ExpressionEvaluator.evaluate(ctx(), new ExpressionEvaluator.Request(
                "simple", "${body}",
                "0042", null, null, null, "java.lang.Integer"));
        assertThat(integration.lastAction().getString("resultType")).isEqualTo("java.lang.Integer");
        assertThat(typed.getString("result")).isEqualTo("42");
        assertThat(typed.get("note")).isNull();

        // any language can be a predicate: the action says so, and the console answers true or false
        JsonObject predicate = ExpressionEvaluator.evaluate(ctx(), new ExpressionEvaluator.Request(
                "constant",
                "true", null, null, null, true, null));
        assertThat(integration.lastAction().getString("predicate")).isEqualTo("true");
        assertThat(predicate.getString("result")).isEqualTo("true");
    }

    /**
     * CAMEL-28616: a jsonpath that calculates gets jayway's error about blanks in a name, which sent a model to quote
     * the names; the answer says that JSONPath cannot calculate, and not where else the names are.
     */
    @Test
    void aJsonPathThatCalculatesSaysSo() throws Exception {
        try (FakeIntegration failing = new FakeIntegration(
                PID + 2, root -> Map.of("status", "failed", "exception",
                        Map.of("message", "Use bracket notion ['my prop'] if your property contains blank characters."
                                          + " position: 33")))) {
            ToolContext ctx = new ToolContext();
            ctx.selectProcess(PID + 2);

            assertThatThrownBy(() -> ExpressionEvaluator.evaluate(ctx, "jsonpath",
                    "$[0].items[?(@.qty > 0)].{qty * price}", "[{\"items\": [{\"qty\": 2, \"price\": 5}]}]"))
                    .isInstanceOf(ToolExecutionException.class)
                    .hasMessageStartingWith("Use bracket notion ['my prop'] if your property contains blank characters."
                                            + " position: 33; JSONPath selects values and cannot calculate")
                    // the groovy form, with the path and the names of the expression (CAMEL-28806)
                    .hasMessageContaining("such as body[0].items.sum { it.qty * it.price }");
        }
    }

    /** CAMEL-28604: the options of the language go to the eval action, and the integration sets them as a route. */
    @Test
    void theOptionsOfTheLanguageGoToTheAction() throws Exception {
        JsonObject result = ExpressionEvaluator.evaluate(ctx(), new ExpressionEvaluator.Request(
                "simple", " ${body} ", "abc", null, null, null, null, Map.of("trim", false)));

        JsonObject sent = integration.lastAction().getMap("options");
        assertThat(sent.getBoolean("trim")).isFalse();
        assertThat(result.getString("result")).isEqualTo(" abc ");
        assertThat(result.get("note")).isNull();

        // an integration before Camel 4.25 ignores them, so they are tried locally (CAMEL-28616): a model that was
        // told to evaluate without selecting the integration repeated the same call instead
        Files.writeString(CommandLineHelper.getCamelDir().resolve(PID + "-status.json"),
                "{\"context\": {\"name\": \"orders\", \"version\": \"4.24.0\"}}");
        int taken = integration.actions().size();
        JsonObject older = ExpressionEvaluator.evaluate(ctx(), new ExpressionEvaluator.Request(
                "simple", " ${body} ", "abc", null, null, null, null, Map.of("trim", false)));
        assertThat(older.getString("status")).isEqualTo("ok");
        assertThat(older.getString("result")).isEqualTo(" abc ");
        assertThat(older.getString("evaluatedIn")).startsWith("a local scratch context");
        assertThat(older.getString("note")).isEqualTo(
                "the integration runs Camel 4.24.0, which ignores options (taken from Camel 4.25 on), so this was"
                                                      + " evaluated locally");
        assertThat(integration.actions()).hasSize(taken);

        // without options it still goes to the integration
        JsonObject plain = ExpressionEvaluator.evaluate(ctx(), "simple", "${body}", "abc");
        assertThat(plain.getString("evaluatedIn")).startsWith("the running integration");
    }

    /** A JSON list or object keeps its type, so a groovy headers.rows[0].total works in the integration too. */
    @Test
    void aJsonValueKeepsItsType() {
        Map<String, Object> headers = ExpressionEvaluator.parseValues("headers", "{\"rows\": [{\"total\": 3}]}");
        ExpressionEvaluator.evaluate(ctx(), new ExpressionEvaluator.Request(
                "simple", "${header.rows}", null, headers,
                null, null, null));

        JsonObject header = (JsonObject) List.copyOf(integration.lastAction().getCollection("headers")).get(0);
        assertThat(header.get("value")).isInstanceOf(List.class);
    }

    /** The class and shape of the value come from the integration, as it answers them (CAMEL-28597). */
    @Test
    void theClassAndShapeOfTheResultComeFromTheIntegration() {
        Map<String, Object> headers = ExpressionEvaluator.parseValues("headers",
                "{\"rows\": [{\"sku\": \"ABC\", \"total\": 3}]}");
        JsonObject result = ExpressionEvaluator.evaluate(ctx(), new ExpressionEvaluator.Request(
                "simple", "${header.rows}", null, headers, null, null, null));

        assertThat(result.getString("evaluatedIn")).startsWith("the running integration");
        assertThat(result.getString("status")).isEqualTo("ok");
        assertThat(result.getString("resultClass")).isNotBlank();
        assertThat(result.getString("resultShape")).isEqualTo("a List of 1 element, a Map of 2 keys: sku, total");
        // as JSON, as the integration gives it from Camel 4.25 on (CAMEL-28607)
        assertThat(result.getString("result")).isEqualTo("[{\"sku\":\"ABC\",\"total\":3}]");
        assertThat(result.getString("note")).isEqualTo("the result is shown as JSON");

        JsonObject text = ExpressionEvaluator.evaluate(ctx(), "simple", "${body}", "ABC");
        assertThat(text.getString("resultClass")).isEqualTo("java.lang.String");
        assertThat(text.get("resultShape")).isNull();
    }

    /** An integration before Camel 4.25 answers without the JSON of the result: the result stays its text. */
    @Test
    void anIntegrationBefore425GivesTheTextOfTheResult() throws Exception {
        try (FakeIntegration older = new FakeIntegration(
                PID + 1, root -> Map.of("status", "success", "result", "{sku=ABC}",
                        "resultClass", "java.util.LinkedHashMap", "resultShape", "a Map of 1 key: sku"))) {
            ToolContext ctx = new ToolContext();
            ctx.selectProcess(PID + 1);

            JsonObject result = ExpressionEvaluator.evaluate(ctx, "simple", "${header.line}", "ABC");

            assertThat(result.getString("result")).isEqualTo("{sku=ABC}");
            assertThat(result.getString("resultShape")).isEqualTo("a Map of 1 key: sku");
            assertThat(result.get("note")).isNull();
        }
    }

    /**
     * An integration before Camel 4.24 reads every value of a header as text, and has no resultType: the list goes as
     * JSON text, and the answer says that resultType is not used there.
     */
    @Test
    void anIntegrationBefore424GetsTextAndANoteOnTheResultType() throws Exception {
        Files.writeString(CommandLineHelper.getCamelDir().resolve(PID + "-status.json"),
                "{\"context\": {\"name\": \"orders\", \"version\": \"4.23.0\"}}");
        Map<String, Object> headers = ExpressionEvaluator.parseValues("headers", "{\"rows\": [{\"total\": 3}]}");

        JsonObject result = ExpressionEvaluator.evaluate(ctx(), new ExpressionEvaluator.Request(
                "simple", "${body}",
                "1", headers, null, null, "java.lang.Integer"));

        assertThat(result.getString("note")).contains("the integration runs Camel 4.23.0, which ignores resultType");
        JsonObject header = (JsonObject) List.copyOf(integration.lastAction().getCollection("headers")).get(0);
        assertThat(header.get("value")).isEqualTo("[{\"total\":3}]");
    }

    /**
     * The XPath of a route that fails in the integration gets the same hint as a local evaluation, with the error the
     * tool answers (a failed eval action is a tool error).
     */
    @Test
    void anXPathErrorOfTheIntegrationGetsTheHint() throws Exception {
        try (FakeIntegration failing = new FakeIntegration(
                PID + 1, root -> Map.of("status", "failed", "exception",
                        Map.of("message", "Invalid xpath: boolean(/x). Reason: javax.xml.xpath.XPathExpressionException:"
                                          + " com.sun.org.apache.xpath.internal.XPathException: Can not convert #BOOLEAN to a"
                                          + " NodeList!")))) {
            ToolContext ctx = new ToolContext();
            ctx.selectProcess(PID + 1);

            assertThatThrownBy(() -> ExpressionEvaluator.evaluate(ctx, "xpath", "boolean(/x)", "<x/>"))
                    .isInstanceOf(ToolExecutionException.class)
                    .hasMessageStartingWith("Invalid xpath: boolean(/x).")
                    .hasMessageContaining("NodeList!; this XPath returns a boolean, not nodes: pass predicate=true");
            assertThat(failing.actions()).hasSize(1);
        }
    }

    /**
     * An integration before Camel 4.24 refuses the elvis operator inside ${...}: the tool error says how to write it
     * there, as the answer of an evaluation that works does (CAMEL-26401).
     */
    @Test
    void anElvisInsideThePlaceholderRefusedByAnOlderIntegrationGetsTheRewrite() throws Exception {
        Files.writeString(CommandLineHelper.getCamelDir().resolve((PID + 1) + "-status.json"),
                "{\"context\":{\"version\":\"4.22.1\"}}");
        try (FakeIntegration failing = new FakeIntegration(
                PID + 1, root -> Map.of("status", "failed", "exception",
                        Map.of("message", "${ cannot accept ?: at location 17")))) {
            ToolContext ctx = new ToolContext();
            ctx.selectProcess(PID + 1);

            assertThatThrownBy(() -> ExpressionEvaluator.evaluate(ctx, "simple", "${header.missing ?: 10}", null))
                    .isInstanceOf(ToolExecutionException.class)
                    .hasMessageStartingWith("${ cannot accept ?: at location 17; ")
                    .hasMessageContaining("needs Camel 4.24 or later")
                    .hasMessageContaining("(here Camel 4.22.1)")
                    .hasMessageEndingWith("write it after the function: `${header.missing} ?: 10`");
        }
    }

    /**
     * A field read on a body passed as JSON text fails in the integration too (r28 connect-stock-api step 2): it is
     * read on the parsed body, in a local context, with the error of the integration in the note.
     */
    @Test
    void aFieldOfAJsonTextBodyIsReadOnTheParsedData() throws Exception {
        String error = "No such property: sku for class: java.lang.String (the body is text (a String), not parsed data:"
                       + " unmarshal it first (unmarshal: json) to read its fields)";
        try (FakeIntegration failing = new FakeIntegration(
                PID + 1, root -> Map.of("status", "failed", "exception", Map.of("message", error)))) {
            ToolContext ctx = new ToolContext();
            ctx.selectProcess(PID + 1);

            JsonObject result = ExpressionEvaluator.evaluate(ctx, "groovy", "body.find { it.sku == 'ABC' }",
                    "[{\"sku\": \"ABC\", \"qty\": 10}]");
            assertThat(result.getString("status")).isEqualTo("ok");
            assertThat(result.getString("result")).isEqualTo("{\"sku\":\"ABC\",\"qty\":10}");
            assertThat(result.getString("evaluatedIn"))
                    .isEqualTo("a local scratch context, with the body parsed from its JSON text");
            // the error on the text only says that the body is text (CAMEL-28806)
            assertThat(result.getString("note")).endsWith("; on the text itself it fails (the body is text, not data);"
                                                          + " the result is shown as JSON");
            // a body that is no JSON: the error of the integration
            assertThatThrownBy(() -> ExpressionEvaluator.evaluate(ctx, "groovy", "body.find { it.sku == 'ABC' }", "ABC"))
                    .isInstanceOf(ToolExecutionException.class).hasMessage(error);
        }
    }

    /**
     * CAMEL-28609: a name that the parsed body has not either fails there too, and that error is the answer, not the
     * error of the integration with its advice to unmarshal the text.
     */
    @Test
    void aFieldThatTheParsedBodyHasNotEitherGivesTheErrorThere() throws Exception {
        String error = "No such property: skuu for class: java.lang.String (the body is text (a String), not parsed"
                       + " data: unmarshal it first (unmarshal: json) to read its fields)";
        try (FakeIntegration failing = new FakeIntegration(
                PID + 1, root -> Map.of("status", "failed", "exception", Map.of("message", error)))) {
            ToolContext ctx = new ToolContext();
            ctx.selectProcess(PID + 1);

            JsonObject result = ExpressionEvaluator.evaluate(ctx, "groovy", "body.collect { it.skuu.toUpperCase() }",
                    "[{\"sku\": \"ABC\"}]");
            assertThat(result.getString("status")).isEqualTo("error");
            assertThat(result.getString("error")).contains("toUpperCase()").doesNotContain("unmarshal");
            assertThat(result.getString("evaluatedIn")).isEqualTo(ExpressionEvaluator.PARSED_BODY);
            assertThat(result.getString("note"))
                    .endsWith("; on the text itself it fails: No such property: skuu for class: java.lang.String");
        }
    }

    /**
     * CAMEL-28804, q4s night (Dec 2026), route-batch-file step 2: ${body[amount]} on a CSV line failed in the
     * integration 17 times in a row. The failure is the answer of the integration, the same each time, so it counts
     * against the repeat budget; and it says that the body is CSV text to unmarshal first.
     */
    @Test
    void anExpressionThatFailsInTheIntegrationFailsTheSameWayEachTime() throws Exception {
        String error = "Failed to invoke method: [amount] on java.lang.String due to:"
                       + " java.lang.IndexOutOfBoundsException: Key: amount not found in bean";
        try (FakeIntegration failing = new FakeIntegration(
                PID + 1, root -> Map.of("status", "failed", "exception", Map.of("message", error)))) {
            ToolContext ctx = new ToolContext();
            ctx.selectProcess(PID + 1);

            assertThatThrownBy(() -> ExpressionEvaluator.evaluate(ctx, "simple", "${body[amount]}",
                    "PAY001,ORD001,Alice,not-a-number,EUR"))
                    .isInstanceOfSatisfying(ToolExecutionException.class, e -> {
                        assertThat(e.isSameEachTime()).isTrue();
                        assertThat(e.getMessage()).startsWith(error + "; the body is CSV text, not data: in a route,"
                                                              + " unmarshal: csv gives a List of rows")
                                .endsWith("camel_eval_dataformat with dataFormat csv shows what the unmarshal gives"
                                          + " for this body");
                    });
            // without a note
            assertThatThrownBy(() -> ExpressionEvaluator.evaluate(ctx, "simple", "${body[amount]}", "PAY001"))
                    .isInstanceOfSatisfying(ToolExecutionException.class, e -> {
                        assertThat(e.isSameEachTime()).isTrue();
                        assertThat(e.getMessage()).isEqualTo(error);
                    });
        }
    }

    /**
     * CAMEL-28806, q4q connect-sftp-transfer step 2: groovy on a List of Maps as Groovy prints it failed in the
     * integration, which said to unmarshal it as json; the answer says to pass JSON text instead, without that advice.
     */
    @Test
    void aBodyAsGroovyPrintsItIsToPassAsJsonText() throws Exception {
        String error = "No such property: amount for class: java.lang.String (the body is text (a String), not parsed"
                       + " data: unmarshal it first (unmarshal: json) to read its fields)";
        try (FakeIntegration failing = new FakeIntegration(
                PID + 9, root -> Map.of("status", "failed", "exception", Map.of("message", error)))) {
            ToolContext ctx = new ToolContext();
            ctx.selectProcess(PID + 9);

            assertThatThrownBy(() -> ExpressionEvaluator.evaluate(ctx, "groovy",
                    "body.collect { it['amount'] as BigDecimal }.sum()", "[[id: 1, amount: 100], [id: 2, amount: 200]]"))
                    .isInstanceOfSatisfying(ToolExecutionException.class, e -> {
                        assertThat(e.isSameEachTime()).isTrue();
                        assertThat(e.getMessage()).startsWith("No such property: amount for class: java.lang.String;"
                                                              + " the body is a List of Maps as Groovy or Java prints it")
                                .doesNotContain("unmarshal it first");
                    });
        }
    }

    /**
     * CAMEL-28806, e2e check of the benchmark session: when the expression failed in the integration and is answered on
     * the parsed body, the notes were in the answer twice, once from the error of the integration and once for the
     * answer itself (2,000 characters for q4r transform-order-mapping step 2).
     */
    @Test
    void theNotesOfAnAnswerOnTheParsedBodyAreThereOnce() throws Exception {
        String error = "Key: lines not found in bean: {\"orderId\": \"ORD-2002\", \"lines\": [{\"qty\": 3,"
                       + " \"price\": 9.5}]} of type: java.lang.String using OGNL path [[lines]] (the body is text (a"
                       + " String): unmarshal it first (unmarshal: json) to read its fields)";
        try (FakeIntegration failing = new FakeIntegration(
                PID + 10, root -> Map.of("status", "failed", "exception", Map.of("message", error)))) {
            ToolContext ctx = new ToolContext();
            ctx.selectProcess(PID + 10);

            JsonObject result = ExpressionEvaluator.evaluate(ctx, "simple", "${body[lines].{qty * price}.sum()}",
                    "{\"orderId\": \"ORD-2002\", \"lines\": [{\"qty\": 3, \"price\": 9.5}]}");
            assertThat(result.getString("evaluatedIn")).isEqualTo(ExpressionEvaluator.PARSED_BODY);
            String note = result.getString("note");
            assertThat(note).containsOnlyOnce("simple cannot calculate over a list")
                    .containsOnlyOnce("the body is JSON text")
                    // the error on the text names the body, and does not repeat it
                    .contains("on the text itself it fails: Key: lines not found in bean: the body of type:"
                              + " java.lang.String using OGNL path [[lines]]")
                    .doesNotContain("ORD-2002");

            result = ExpressionEvaluator.evaluate(ctx, "groovy", "body.orderId", "[{\"orderId\": \"ORD-1001\"}]");
            assertThat(result.getString("note")).containsOnlyOnce("the body is a JSON array of 1 element");
        }
    }

    private static JsonObject keyValue(String key, Object value) {
        JsonObject jo = new JsonObject();
        jo.put("key", key);
        jo.put("value", value);
        return jo;
    }

    private static ToolContext ctx() {
        ToolContext ctx = new ToolContext();
        ctx.selectProcess(PID);
        return ctx;
    }

    // the eval action of the CLI connector: the values of the action as they are, to the eval-language console
    private Object eval(JsonObject root) {
        Object predicate = root.get("predicate");
        Map<String, Object> options = new HashMap<>();
        options.put("language", root.getStringOrDefault("language", "simple"));
        options.put("predicate", predicate != null && Boolean.parseBoolean(predicate.toString()));
        options.put("template", root.getStringOrDefault("template", ""));
        options.put("body", root.getStringOrDefault("body", ""));
        options.put("headers", values(root, "headers"));
        options.put("variables", values(root, "variables"));
        if (root.getString("resultType") != null) {
            options.put("resultType", root.getString("resultType"));
        }
        if (root.getMap("options") != null) {
            options.put("options", root.getMap("options"));
        }
        return console.call(DevConsole.MediaType.JSON, options);
    }

    private static Map<String, Object> values(JsonObject root, String name) {
        Map<String, Object> values = new LinkedHashMap<>();
        Collection<JsonObject> list = root.getCollection(name);
        if (list != null) {
            list.forEach(jo -> values.put(jo.getString("key"), jo.get("value")));
        }
        return values;
    }
}
