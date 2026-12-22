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

import java.util.List;
import java.util.Map;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RepeatedToolCallsTest {

    /** What the note says after the next step, on the third identical call. */
    private static final String ASKED_3_TIMES = "You asked this 3 times now with the same arguments, and the answer is"
                                                + " the same each time: it is in your earlier tool result.";

    private final RepeatedToolCalls calls = new RepeatedToolCalls();
    private final ToolDescriptor catalogDoc = ToolRegistry.findTool("camel_catalog_doc");

    /** Simulates a successful call: repeatOf returns null, then we record the successful answer. */
    private void successfulCall(ToolDescriptor tool, Map<String, ?> args) {
        JsonObject note = calls.repeatOf(tool, args);
        assertThat(note).as("expected tool to run (repeatOf returned null)").isNull();
        calls.recordSuccessfulAnswer(tool, args);
    }

    @Test
    void theFirstTwoIdenticalCallsAreAnsweredInFullTheThirdGetsANote() {
        Map<String, String> sql = Map.of("name", "sql");
        successfulCall(catalogDoc, sql);
        successfulCall(catalogDoc, sql);

        JsonObject note = calls.repeatOf(catalogDoc, sql);
        assertThat(note).isNotNull();
        assertThat(note.getBoolean("repeated")).isTrue();
        assertThat(note.getString("tool")).isEqualTo("camel_catalog_doc");
        assertThat(note.getInteger("timesAsked")).isEqualTo(3);
        // the next step first, then the fact, with the count of timesAsked (CAMEL-26875)
        assertThat(note.getString("note"))
                .startsWith("Go on with the options the earlier answer gave: write the file with camel_write_file")
                .endsWith(ASKED_3_TIMES);
        // a page that was cut was not answered in full: the note says how to get the sections it left out
        assertThat(note.getString("note")).doesNotContain("in full").contains("docPage=<section title>");

        // from the fourth, a catalog read is refused: the MCP server answers it as a tool error
        JsonObject fourth = calls.repeatOf(catalogDoc, sql);
        assertThat(fourth.getInteger("timesAsked")).isEqualTo(4);
        assertThat(fourth.getBoolean(RepeatedToolCalls.REFUSED)).isTrue();
        assertThat(fourth.getString("note"))
                .startsWith("Not answered again: you asked camel_catalog_doc this 4 times with the same arguments")
                .contains("Your next call should be camel_write_file or camel_edit_file");
    }

    @Test
    void theFirstNoteOfADocAnswerGivesItsYamlExamplesAgain() {
        // qwen4 (Dec 2026) asked one Rest DSL section 18 times in a row: the note gives what it can adapt and write
        Map<String, String> section = Map.of("name", "rest-dsl", "docPage", "Binding to POJOs using data formats");
        JsonObject answer = new JsonObject();
        answer.put("doc", """
                == Binding to POJOs using data formats

                [tabs]
                ====
                Java::
                +
                [source,java]
                ----
                rest("/users/").post().type(UserPojo.class);
                ----

                YAML::
                +
                [source,yaml]
                ----
                - rest:
                    post:
                      - type: com.foo.UserPojo
                ----
                ====
                """);
        for (int i = 0; i < 2; i++) {
            assertThat(calls.repeatOf(catalogDoc, section)).isNull();
            calls.recordSuccessfulAnswer(catalogDoc, section, answer);
        }

        JsonObject note = calls.repeatOf(catalogDoc, section);
        assertThat(note.getBoolean("repeated")).isTrue();
        assertThat(note.get(RepeatedToolCalls.REFUSED)).isNull();
        assertThat((List<Object>) note.get("yamlExamples"))
                .containsExactly("- rest:\n    post:\n      - type: com.foo.UserPojo");
        assertThat(note.getString("note")).startsWith("The answer is the same as before, so here are only its YAML"
                                                      + " examples: adapt one of them and write the file");

        JsonObject fourth = calls.repeatOf(catalogDoc, section);
        assertThat(fourth.getBoolean(RepeatedToolCalls.REFUSED)).isTrue();
        assertThat(fourth.get("yamlExamples")).isNull();
    }

    @Test
    void onlyShortYamlExamplesAreKeptAndAtMostThree() {
        String block = "[source,yaml]\n----\n- route: %s\n----\n";
        String doc = "[source,java]\n----\nfrom(\"a\");\n----\n" + block.formatted("one")
                     + block.formatted("x".repeat(RepeatedToolCalls.MAX_EXAMPLE_LENGTH)) + block.formatted("two")
                     + block.formatted("three") + block.formatted("four");
        assertThat(RepeatedToolCalls.yamlExamples(doc))
                .containsExactly("- route: one", "- route: two", "- route: three");
        assertThat(RepeatedToolCalls.yamlExamples("no examples here")).isEmpty();
    }

    @Test
    void aToolThatIsNeitherACatalogReadNorAnEvaluationIsNotRefused() {
        ToolDescriptor validate = ToolRegistry.findTool("camel_validate_source");
        Map<String, String> source = Map.of("content", "- route:\n    from: timer:x", "file", "x.camel.yaml");
        assertThat(validate.isDeterministic(source)).isTrue();
        successfulCall(validate, source);
        successfulCall(validate, source);
        calls.repeatOf(validate, source);
        JsonObject fourth = calls.repeatOf(validate, source);
        assertThat(fourth.get(RepeatedToolCalls.REFUSED)).isNull();
        assertThat(fourth.getString("note")).contains("You asked this 4 times now");
    }

    /**
     * CAMEL-28804, q4s night (Dec 2026), transform-order-mapping step 3: the same xpath evaluated 14 times in a row,
     * and the same note came back 12 times. As for a catalog read, the identical call after the note is refused.
     */
    @Test
    void anIdenticalEvaluationAfterItsNoteIsRefused() {
        ToolDescriptor eval = ToolRegistry.findTool("camel_eval_expression");
        Map<String, String> expr = Map.of("expression", "//s:item/available", "language", "xpath", "body", "<stock/>");
        successfulCall(eval, expr);
        successfulCall(eval, expr);
        assertThat(calls.repeatOf(eval, expr).get(RepeatedToolCalls.REFUSED)).isNull();

        JsonObject fourth = calls.repeatOf(eval, expr);
        assertThat(fourth.getBoolean(RepeatedToolCalls.REFUSED)).isTrue();
        assertThat(fourth.getInteger("timesAsked")).isEqualTo(4);
        assertThat(fourth.getString("note"))
                .isEqualTo("Not answered again: you asked camel_eval_expression this 4 times with the same arguments,"
                           + " and the answer does not change: it is in your earlier tool result. Change the expression"
                           + " or the message (body, headers, variables) to learn something new. Or go on with the next"
                           + " step of your task.");

        // a data format, too
        ToolDescriptor dataFormat = ToolRegistry.findTool("camel_eval_dataformat");
        Map<String, String> csv = Map.of("dataFormat", "csv", "body", "a,b");
        successfulCall(dataFormat, csv);
        successfulCall(dataFormat, csv);
        calls.repeatOf(dataFormat, csv);
        assertThat(calls.repeatOf(dataFormat, csv).getBoolean(RepeatedToolCalls.REFUSED)).isTrue();
    }

    /**
     * CAMEL-28804, q4s night (Dec 2026), route-batch-file step 2: ${body[amount]} on a CSV line failed in the running
     * integration with the same error 17 times in a row, answered in full each time, as a call that failed did not
     * count. A failure that is the answer to the arguments counts: the third call says what it was, the fourth is
     * refused.
     */
    @Test
    void anEvaluationThatFailsTheSameWayEachTimeCounts() {
        ToolDescriptor eval = ToolRegistry.findTool("camel_eval_expression");
        Map<String, String> expr = Map.of("expression", "${body[amount]}", "body", "PAY001,ORD001,Alice,12.50,EUR");
        String error = "Failed to invoke method: [amount] on java.lang.String";
        for (int i = 0; i < 2; i++) {
            assertThat(calls.repeatOf(eval, expr)).isNull();
            calls.recordFailedAnswer(eval, expr, error);
        }

        JsonObject third = calls.repeatOf(eval, expr);
        assertThat(third.getBoolean("repeated")).isTrue();
        assertThat(third.get(RepeatedToolCalls.REFUSED)).isNull();
        assertThat(third.getString("note"))
                .isEqualTo("The answer was: " + error + ". Change the expression or the message (body, headers,"
                           + " variables) as the error says. You asked this 3 times now with the same arguments, and the"
                           + " answer is the same each time.");

        JsonObject fourth = calls.repeatOf(eval, expr);
        assertThat(fourth.getBoolean(RepeatedToolCalls.REFUSED)).isTrue();
        assertThat(fourth.getString("note"))
                .isEqualTo("Not answered again: you asked camel_eval_expression this 4 times with the same arguments,"
                           + " and it fails the same way each time: " + error + ". Change the expression or the message"
                           + " (body, headers, variables) as the error says.");

        // an expression whose answer can change is not counted
        Map<String, String> random = Map.of("expression", "${random(1,10)}");
        for (int i = 0; i < 3; i++) {
            calls.recordFailedAnswer(eval, random, error);
        }
        assertThat(calls.repeatOf(eval, random)).isNull();
    }

    @Test
    void aRepeatedMissSaysWhatTheAnswerWasAndStillCounts() {
        // the hint of the tool, to write the file with the options the answer gave, did not fit a miss (CAMEL-26932)
        Map<String, String> kafak = Map.of("name", "kafak");
        JsonObject miss = new JsonObject();
        miss.put("error", "Artifact not found: kafak");
        miss.put("suggestions", new JsonArray(List.of("kafka")));
        for (int i = 0; i < 2; i++) {
            assertThat(calls.repeatOf(catalogDoc, kafak)).isNull();
            calls.recordSuccessfulAnswer(catalogDoc, kafak, miss);
        }

        JsonObject note = calls.repeatOf(catalogDoc, kafak);
        assertThat(note.getBoolean("repeated")).isTrue();
        assertThat(note.getInteger("timesAsked")).isEqualTo(3);
        assertThat(note.getString("note"))
                .startsWith("The answer was: Artifact not found: kafak. Use one of the suggestions instead: kafka.")
                .contains("You asked this 3 times now")
                .doesNotContain("camel_write_file");
        assertThat(note.get("suggestions")).isEqualTo(List.of("kafka"));
    }

    /**
     * q4h night (qwen4, Dec 2026): the note of a miss, the same text each time, came 21 times in a row for a doc
     * section that does not exist. As for an answer that was found, the call after the note is refused.
     */
    @Test
    void aMissAskedAgainAfterItsNoteIsRefused() {
        Map<String, String> section = Map.of("name", "split", "docPage", "stopOnException");
        JsonObject miss = new JsonObject();
        miss.put("error", "The EIP split has no section 'stoponexception'");
        for (int i = 0; i < 2; i++) {
            assertThat(calls.repeatOf(catalogDoc, section)).isNull();
            calls.recordSuccessfulAnswer(catalogDoc, section, miss);
        }
        assertThat(calls.repeatOf(catalogDoc, section).get(RepeatedToolCalls.REFUSED)).isNull();

        JsonObject fourth = calls.repeatOf(catalogDoc, section);
        assertThat(fourth.getBoolean(RepeatedToolCalls.REFUSED)).isTrue();
        assertThat(fourth.getInteger("timesAsked")).isEqualTo(4);
        assertThat(fourth.getString("note"))
                .isEqualTo("Not answered again: you asked camel_catalog_doc this 4 times with the same arguments, and"
                           + " the answer is the same each time: The EIP split has no section 'stoponexception'. Write"
                           + " the file of your task with camel_write_file or camel_edit_file: the write checks the"
                           + " options against the catalog, and its answer says what to change.");

        // with suggestions, the refusal names them
        Map<String, String> kafak = Map.of("name", "kafak");
        JsonObject typo = new JsonObject();
        typo.put("error", "Artifact not found: kafak");
        typo.put("suggestions", new JsonArray(List.of("kafka")));
        for (int i = 0; i < 2; i++) {
            calls.recordSuccessfulAnswer(catalogDoc, kafak, typo);
        }
        calls.repeatOf(catalogDoc, kafak);
        assertThat(calls.repeatOf(catalogDoc, kafak).getString("note"))
                .contains("Artifact not found: kafak. Ask for one of these instead: kafka, or write the file of your"
                          + " task");

        // an evaluation that fails is refused with its own text, not the catalog's (CAMEL-28804)
        ToolDescriptor eval = ToolRegistry.findTool("camel_eval_expression");
        Map<String, String> expr = Map.of("expression", "${foo(}", "body", "x");
        JsonObject bad = new JsonObject();
        bad.put("error", "Unknown function: foo(");
        for (int i = 0; i < 2; i++) {
            calls.recordSuccessfulAnswer(eval, expr, bad);
        }
        calls.repeatOf(eval, expr);
        assertThat(calls.repeatOf(eval, expr).getString("note"))
                .contains("it fails the same way each time: Unknown function: foo(.")
                .doesNotContain("camel_write_file");
    }

    @Test
    void aRepeatedMissWithoutSuggestionsSaysToAskWithOtherArguments() {
        Map<String, String> nope = Map.of("name", "nosuchthing");
        JsonObject miss = new JsonObject();
        miss.put("error", "Artifact not found: nosuchthing");
        calls.recordSuccessfulAnswer(catalogDoc, nope, miss);
        calls.recordSuccessfulAnswer(catalogDoc, nope, miss);

        JsonObject note = calls.repeatOf(catalogDoc, nope);
        assertThat(note.getString("note"))
                .startsWith("The answer was: Artifact not found: nosuchthing. Ask with other arguments instead.");
        assertThat(note.get("suggestions")).isNull();
    }

    /**
     * r32, a Citrus test step: camel_catalog_sample had no sample of 'send message' as an EIP, and the model asked the
     * same 11 or 12 more times, until its tool calls were spent, without writing the test. The note starts with the
     * next step: write the file, whose checks say what to change (CAMEL-26875).
     */
    @Test
    void aRepeatedSampleCallIsToldToWriteTheFile() {
        ToolDescriptor sample = ToolRegistry.findTool("camel_catalog_sample");
        Map<String, String> sendMessage = Map.of("name", "send message", "kind", "eip");
        successfulCall(sample, sendMessage);
        successfulCall(sample, sendMessage);

        JsonObject note = calls.repeatOf(sample, sendMessage);
        assertThat(note.getString("tool")).isEqualTo("camel_catalog_sample");
        assertThat(note.getInteger("timesAsked")).isEqualTo(3);
        assertThat(note.getString("note")).isEqualTo("Write the file now with camel_write_file: when the earlier answer"
                                                     + " had no sample, asking again gives none either. The write checks"
                                                     + " the file, and its answer says what to change (for a Citrus test:"
                                                     + " which actions it takes). " + ASKED_3_TIMES);
    }

    /**
     * r34, a Citrus test step: the answer "No sample for 'send request'" is a miss, and its note said to ask with other
     * arguments; the model asked for the same sample 10 times in all, and the step failed. A miss without suggestions
     * gets the next step the tool has for a miss: write the file.
     */
    @Test
    void aRepeatedSampleMissIsToldToWriteTheFile() {
        ToolDescriptor sample = ToolRegistry.findTool("camel_catalog_sample");
        Map<String, String> sendRequest = Map.of("name", "send request");
        // the answer of camel_catalog_sample to a name it has no sample of
        JsonObject miss = new JsonObject();
        miss.put("error", "No sample for 'send request'");
        miss.put("suggestions", new JsonArray());
        for (int i = 0; i < 2; i++) {
            assertThat(calls.repeatOf(sample, sendRequest)).isNull();
            calls.recordSuccessfulAnswer(sample, sendRequest, miss);
        }

        JsonObject note = calls.repeatOf(sample, sendRequest);
        assertThat(note.getInteger("timesAsked")).isEqualTo(3);
        assertThat(note.getString("note")).isEqualTo("The answer was: No sample for 'send request'. Write the file now"
                                                     + " with camel_write_file: asking again gives no sample either. The"
                                                     + " write checks the file, and its answer says what to change (for a"
                                                     + " Citrus test: which actions it takes). You asked this 3 times now"
                                                     + " with the same arguments, and the answer is the same each time.");
    }

    @Test
    void aRepeatedSampleMissWithSuggestionsIsToldToUseOne() {
        ToolDescriptor sample = ToolRegistry.findTool("camel_catalog_sample");
        Map<String, String> sendMessage = Map.of("name", "send message");
        JsonObject miss = new JsonObject();
        miss.put("error", "No sample for 'send message'");
        miss.put("suggestions", new JsonArray(List.of("eventMessage")));
        calls.recordSuccessfulAnswer(sample, sendMessage, miss);
        calls.recordSuccessfulAnswer(sample, sendMessage, miss);

        assertThat(calls.repeatOf(sample, sendMessage).getString("note"))
                .startsWith("The answer was: No sample for 'send message'. Use one of the suggestions instead:"
                            + " eventMessage.")
                .doesNotContain("camel_write_file");
    }

    @Test
    void aRepeatedFindIsToldToUseAMatchOrAnotherTerm() {
        ToolDescriptor find = ToolRegistry.findTool("camel_catalog_find");
        Map<String, String> term = Map.of("term", "send message");
        successfulCall(find, term);
        successfulCall(find, term);

        assertThat(calls.repeatOf(find, term).getString("note"))
                .isEqualTo("Use a match from the earlier answer, or ask with another term; then write the file with"
                           + " camel_write_file. " + ASKED_3_TIMES);
    }

    @Test
    void aToolWithoutAHintIsToldToGoOnWithTheTask() {
        // every deterministic tool of the shared set has a hint, so a tool of the test
        ToolDescriptor lookup = ToolDescriptor.tool("test_lookup", "A lookup without a hint").deterministic(true);
        assertThat(lookup.repeatHint()).isNull();
        Map<String, String> error = Map.of("error", "No endpoint could be found for: xyz:test");
        successfulCall(lookup, error);
        successfulCall(lookup, error);

        assertThat(calls.repeatOf(lookup, error).getString("note"))
                .isEqualTo("Go on with the next step of your task. " + ASKED_3_TIMES);
    }

    /** The note starts with the hint of the tool, and a sentence of its own follows: a hint is whole sentences. */
    @Test
    void everyHintIsWholeSentences() {
        for (ToolDescriptor tool : ToolRegistry.allTools()) {
            for (String hint : new String[] { tool.repeatHint(), tool.missHint() }) {
                if (hint != null) {
                    assertThat(Character.isUpperCase(hint.charAt(0))).as(tool.name() + ": " + hint).isTrue();
                    assertThat(hint).as(tool.name()).endsWith(".");
                }
            }
        }
    }

    /**
     * r28 connect-stock-api step 2: body.getClass().getName() evaluated 9 times with the same arguments, up to the call
     * limit. The same expression on the same message gets the note from the third call, unless the expression reads
     * what changes from one call to the next.
     */
    @Test
    void anIdenticalEvaluationGetsTheNoteUnlessItsAnswerCanChange() {
        ToolDescriptor eval = ToolRegistry.findTool("camel_eval_expression");
        Map<String, String> args = Map.of("expression", "body.getClass().getName()", "language", "groovy", "body",
                "[{\"sku\": \"ABC\", \"qty\": 10}]");
        successfulCall(eval, args);
        successfulCall(eval, args);
        JsonObject note = calls.repeatOf(eval, args);
        assertThat(note).isNotNull();
        assertThat(note.getString("note")).isEqualTo("Change the expression or the message (body, headers, variables) to"
                                                     + " learn something new. " + ASKED_3_TIMES);
        // another message is another question
        assertThat(calls.repeatOf(eval, Map.of("expression", "body.getClass().getName()", "language", "groovy", "body",
                "[]"))).isNull();
        // a random value, the clock, an id, a property: asked again, the answer can change
        for (String expression : List.of("${random(1,10)}", "${date:now:yyyy-MM-dd}", "${exchangeId}",
                "${properties:stock.url}", "{{stock.url}}")) {
            Map<String, String> changing = Map.of("expression", expression);
            successfulCall(eval, changing);
            successfulCall(eval, changing);
            assertThat(calls.repeatOf(eval, changing)).as(expression).isNull();
        }
    }

    /** CAMEL-25640: a call that throws must not consume the retry budget. */
    @Test
    void aFailedCallDoesNotCountAgainstTheRetryBudget() {
        Map<String, String> sql = Map.of("name", "sql");
        // first call succeeds
        successfulCall(catalogDoc, sql);
        // second call fails (no recordSuccessfulAnswer)
        assertThat(calls.repeatOf(catalogDoc, sql)).isNull();
        // third call: should still answer in full because only one successful call was counted
        assertThat(calls.repeatOf(catalogDoc, sql)).isNull();
        calls.recordSuccessfulAnswer(catalogDoc, sql);
        // now the second successful answer has been recorded — next identical call gets the note
        assertThat(calls.repeatOf(catalogDoc, sql)).isNotNull();
    }

    @Test
    void differentArgumentsAreDifferentQuestions() {
        for (int i = 0; i < 3; i++) {
            successfulCall(catalogDoc, Map.of("name", "sql", "optionsFilter", "param" + i));
        }
    }

    /** A call as the MCP servers make it: the identical call check first, then the same answer check. */
    private JsonObject call(ToolDescriptor tool, Map<String, ?> args, String answer) {
        JsonObject note = calls.repeatOf(tool, args);
        if (note == null) {
            note = calls.sameAnswerOf(tool, args, answer);
        }
        if (note == null) {
            calls.recordSuccessfulAnswer(tool, args, (JsonObject) Jsoner.deserialize(answer, new JsonObject()));
        }
        return note;
    }

    /**
     * q4i night (qwen4, Dec 2026): the model read the same doc section 14 times, each time with another argument that
     * did not change the answer (includeDoc, includeHeaders, includeOptions, a camelVersion, a larger limit). Such a
     * call counts as the earlier call with the same answer.
     */
    @Test
    void anotherArgumentWithTheSameAnswerIsTheSameQuestion() {
        String section = "{\"name\":\"rest\",\"section\":\"Rest producer binding\",\"doc\":\"...\"}";
        Map<String, String> page = Map.of("name", "rest", "docPage", "Rest producer binding");
        assertThat(call(catalogDoc, page, section)).isNull();
        assertThat(call(catalogDoc, Map.of("name", "rest", "docPage", "Rest producer binding", "includeDoc", "true"),
                section)).isNull();

        JsonObject third = call(catalogDoc,
                Map.of("name", "rest", "docPage", "Rest producer binding", "includeHeaders", "true"), section);
        assertThat(third.getInteger("timesAsked")).isEqualTo(3);
        assertThat(third.getString("note")).contains("You asked this 3 times now, with other arguments that give the"
                                                     + " same answer, and the answer is the same each time");
        JsonObject fourth = call(catalogDoc, Map.of("name", "rest", "docPage", "Rest producer binding", "limit", "50"),
                section);
        assertThat(fourth.getBoolean(RepeatedToolCalls.REFUSED)).isTrue();
        assertThat(fourth.getString("note")).startsWith(
                "Not answered again: you asked camel_catalog_doc this 4 times, with other arguments that give the same"
                                                        + " answer");
        // a call with arguments that gave the same answer before is now refused before it runs
        assertThat(calls.repeatOf(catalogDoc, Map.of("name", "rest", "docPage", "Rest producer binding", "limit", "50"))
                .getBoolean(RepeatedToolCalls.REFUSED)).isTrue();

        // another answer is another question; and a tool that is not a catalog read is not compared
        assertThat(call(catalogDoc, Map.of("name", "rest", "docPage", "Rest DSL"), "{\"section\":\"Rest DSL\"}")).isNull();
        ToolDescriptor eval = ToolRegistry.findTool("camel_eval_expression");
        assertThat(calls.sameAnswerOf(eval, Map.of("expression", "${body}"), section)).isNull();
    }

    @Test
    void anEmptyOptionalArgumentAsksTheSameAsLeavingItOut() {
        successfulCall(catalogDoc, Map.of("name", "sql"));
        successfulCall(catalogDoc, Map.of("name", "sql", "kind", ""));
        assertThat(calls.repeatOf(catalogDoc, Map.of("kind", " ", "name", "sql"))).isNotNull();
    }

    @Test
    void toolsThatReadFilesLogsOrTheRunningIntegrationAreNeverCut() {
        // a re-read after an edit and polling the log must keep working
        for (String name : List.of("camel_get_files", "camel_get_log", "camel_get_errors", "camel_validate_source")) {
            ToolDescriptor tool = ToolRegistry.findTool(name);
            assertThat(tool.isDeterministic()).as(name).isFalse();
            for (int i = 0; i < 5; i++) {
                assertThat(calls.repeatOf(tool, Map.of("file", "a.camel.yaml"))).as(name).isNull();
            }
        }
    }

    @Test
    void theCatalogLookupsAreDeterministic() {
        for (String name : List.of("camel_catalog_doc", "camel_catalog_find", "camel_catalog_sample")) {
            assertThat(ToolRegistry.findTool(name).isDeterministic()).as(name).isTrue();
        }
    }

    @Test
    void aNewSessionStartsCountingAgain() {
        Map<String, String> sql = Map.of("name", "sql");
        successfulCall(catalogDoc, sql);
        successfulCall(catalogDoc, sql);
        calls.reset();
        assertThat(calls.repeatOf(catalogDoc, sql)).isNull();
    }

    /** CAMEL-25371: validating the same content is the same question; validating the file on disk is not. */
    @Test
    void validatingTheSameContentIsARepeat() {
        ToolDescriptor validate = ToolRegistry.findTool("camel_validate_source");
        Map<String, String> args = Map.of("file", "route.camel.yaml", "content", "- from:\n    uri: timer:x\n");
        successfulCall(validate, args);
        successfulCall(validate, args);
        JsonObject note = calls.repeatOf(validate, args);
        assertThat(note).isNotNull();
        assertThat(note.getString("note")).startsWith("Change the line the error names");

        Map<String, String> fromDisk = Map.of("file", "route.camel.yaml");
        for (int i = 0; i < 4; i++) {
            assertThat(calls.repeatOf(validate, fromDisk)).isNull();
        }
    }

    /**
     * CAMEL-25371: with a directory the checks read the other files of the project, so after a fix in another file the
     * same content gets another answer: always answered in full.
     */
    @Test
    void validatingContentAgainstADirectoryIsNotARepeat() {
        ToolDescriptor validate = ToolRegistry.findTool("camel_validate_source");
        Map<String, String> args = Map.of("directory", "/work/project", "file", "orders.camel.yaml",
                "content", "- from:\n    uri: timer:x\n    steps:\n      - to: direct:audit\n");
        for (int i = 0; i < 4; i++) {
            assertThat(calls.repeatOf(validate, args)).isNull();
        }
    }

    /**
     * CAMEL-25371: the source is compared exactly, as whitespace can decide the answer (a newline before
     * {@code <?xml}).
     */
    @Test
    void contentThatOnlyDiffersInWhitespaceIsAnotherQuestion() {
        ToolDescriptor validate = ToolRegistry.findTool("camel_validate_source");
        String xml = "<?xml version=\"1.0\"?>\n<routes/>\n";
        Map<String, String> withNewline = Map.of("file", "routes.camel.xml", "content", "\n" + xml);
        successfulCall(validate, withNewline);
        successfulCall(validate, withNewline);
        // the fix (the newline removed) is validated, not answered with the note
        assertThat(calls.repeatOf(validate, Map.of("file", "routes.camel.xml", "content", xml))).isNull();
        // and the key does not hold the source itself
        assertThat(RepeatedToolCalls.key("camel_validate_source", withNewline, "content")).doesNotContain("<routes/>");
    }

    @Test
    void manyCatalogReadsInARowWithoutAWriteGetANoteToWrite() {
        // qwen4 night: one doc section after another, each call a little different, so no identical-call note came
        for (int i = 1; i < RepeatedToolCalls.READS_BEFORE_WRITE_NOTE; i++) {
            assertThat(calls.readNote("camel_catalog_doc")).as("read " + i).isNull();
        }
        String note = calls.readNote("camel_catalog_find");
        assertThat(note).isNotNull()
                .startsWith("You have read " + RepeatedToolCalls.READS_BEFORE_WRITE_NOTE + " catalog answers")
                .contains("camel_write_file");
        assertThat(calls.readNote("camel_catalog_sample")).contains("read 11 catalog answers");
    }

    @Test
    void aWriteOrAnotherToolStartsTheCountOfReadsAgain() {
        for (int i = 0; i < RepeatedToolCalls.READS_BEFORE_WRITE_NOTE; i++) {
            calls.readNote("camel_catalog_doc");
        }
        calls.recordWrite();
        assertThat(calls.readNote("camel_catalog_doc")).as("counted from zero after a write").isNull();

        for (int i = 0; i < RepeatedToolCalls.READS_BEFORE_WRITE_NOTE; i++) {
            calls.readNote("camel_catalog_doc");
        }
        // validating a draft is work on the content, as a write is
        assertThat(calls.readNote("camel_validate_source")).isNull();
        assertThat(calls.readNote("camel_catalog_doc")).isNull();

        for (int i = 0; i < RepeatedToolCalls.READS_BEFORE_WRITE_NOTE; i++) {
            calls.readNote("camel_catalog_doc");
        }
        calls.reset();
        assertThat(calls.readNote("camel_catalog_doc")).as("a new session counts from zero").isNull();
    }
}
