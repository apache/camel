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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-24909: camel_edit_file replaces one snippet, so a change to a file does not rewrite every line of it.
 */
class AuthoringToolsEditTest {

    private static final String ROUTE = """
            - route:
                id: stock-service
                from:
                  uri: direct:one-sku
                  steps:
                    - setBody:
                        expression:
                          jsonpath:
                            expression: "$[?(@.sku == '${header.sku}')]"
                    - log:
                        message: "one"

            - route:
                id: check-stock
                from:
                  uri: direct:check
                  steps:
                    - log:
                        message: "two"
            """;

    private static JsonObject edit(Path dir, String find, String replace) {
        return AuthoringTools.editFile(new ToolContext(), dir, "demo.camel.yaml", find, replace);
    }

    @Test
    void aSnippetIsReplacedAndTheRestOfTheFileIsUntouched(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        JsonObject result = edit(dir, "message: \"two\"", "message: \"two and a half\"");

        assertThat(result.getString("status")).isEqualTo("edited");
        assertThat(result.getInteger("editedAtLine")).isEqualTo(19);
        String after = Files.readString(dir.resolve("demo.camel.yaml"));
        // the line the model would have corrupted by rewriting the whole file is exactly as it was
        assertThat(after).contains("expression: \"$[?(@.sku == '${header.sku}')]\"")
                .contains("message: \"two and a half\"")
                .doesNotContain("message: \"two\"\n");
        assertThat(after.lines().count()).isEqualTo(ROUTE.lines().count());
    }

    @Test
    void escapesLeftInTheSnippetAreReadAsTheNewlinesTheyStandFor(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        // the model built the snippet as a JSON string and left its escapes in it
        JsonObject result = edit(dir,
                "- log:\\n                        message: \"two\"",
                "- log:\\n                        message: \"two and a half\"");

        assertThat(result.getString("status")).isEqualTo("edited");
        String after = Files.readString(dir.resolve("demo.camel.yaml"));
        assertThat(after).contains("message: \"two and a half\"").doesNotContain("\\n");
        assertThat(after.lines().count()).isEqualTo(ROUTE.lines().count());
    }

    @Test
    void aSnippetWrittenAtAnotherIndentationIsPutInAtTheFileOwn(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        // the model wrote both the snippet and its replacement flat against the left margin
        JsonObject result = edit(dir, "- log:\n    message: \"two\"", "- log:\n    message: \"two\"\n- to:\n    uri: mock:end");

        assertThat(result.getString("status")).isEqualTo("edited");
        String after = Files.readString(dir.resolve("demo.camel.yaml"));
        assertThat(after).contains("        - log:\n            message: \"two\"\n"
                                   + "        - to:\n            uri: mock:end");
    }

    @Test
    void aTrimmedMatchInTheMiddleOfTheFileKeepsTheLineAfterItOnItsOwnLine(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        // the first route, so there are lines after the window; the snippet is written flat (a trimmed match)
        JsonObject result = edit(dir, "- log:\n    message: \"one\"", "- log:\n    message: \"ONE\"");

        assertThat(result.getString("status")).isEqualTo("edited");
        String after = Files.readString(dir.resolve("demo.camel.yaml"));
        assertThat(after).contains("            message: \"ONE\"\n\n- route:");
        assertThat(after.lines().count()).isEqualTo(ROUTE.lines().count());
    }

    @Test
    void removingABlockWithATrimmedMatchLeavesNoEmptyLine(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        JsonObject result = edit(dir, "- log:\n    message: \"one\"", "");

        assertThat(result.getString("status")).isEqualTo("edited");
        String after = Files.readString(dir.resolve("demo.camel.yaml"));
        assertThat(after.lines().count()).isEqualTo(ROUTE.lines().count() - 2);
    }

    @Test
    void aMissHandsBackThePartOfTheFileItWasAimingAt(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        JsonObject missing = edit(dir, "uri: direct:nowhere", "x");

        assertThat(missing.getString("status")).isEqualTo("not-found");
        // this file is shorter than the window, so the window is the whole of it
        assertThat(missing.getString("fileWindow")).isEqualTo(ROUTE);
        assertThat(missing.getInteger("windowFromLine")).isEqualTo(1);
        assertThat(missing.getString("message"))
                .contains("fileWindow")
                .contains("rather than writing the whole file");
    }

    @Test
    void aMissInALongFileHandsBackOnlyTheLinesAroundThePlace(@TempDir Path dir) throws IOException {
        StringBuilder sb = new StringBuilder("- route:\n    from:\n      uri: direct:long\n      steps:\n");
        for (int i = 0; i < 200; i++) {
            sb.append("        - log:\n            message: \"step ").append(i).append("\"\n");
        }
        Files.writeString(dir.resolve("demo.camel.yaml"), sb.toString());

        // aimed at a line that is there, with a neighbour that is not
        JsonObject missing = edit(dir, "message: \"step 150\"\n            message: \"nowhere\"", "x");

        assertThat(missing.getString("status")).isEqualTo("not-found");
        String window = missing.getString("fileWindow");
        assertThat(window).contains("step 150").doesNotContain("step 100").doesNotContain("step 199");
        assertThat(window.lines().count()).isLessThanOrEqualTo(2L * 20 + 4);
        assertThat(missing.getInteger("windowFromLine")).isGreaterThan(1);
    }

    @Test
    void textThatIsNotThereOrOccursTwiceIsRefusedWithWhatToDo(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        JsonObject missing = edit(dir, "uri: direct:nowhere", "x");
        assertThat(missing.getString("status")).isEqualTo("not-found");
        assertThat(missing.getString("message")).contains("copy the lines from the file");

        JsonObject twice = edit(dir, "- log:", "- log2:");
        assertThat(twice.getString("status")).isEqualTo("ambiguous");
        assertThat(twice.getInteger("occurrences")).isEqualTo(2);
        assertThat(twice.getString("message")).contains("occurs more than once");
        assertThat(Files.readString(dir.resolve("demo.camel.yaml"))).isEqualTo(ROUTE);
    }

    /** CAMEL-24909: the same lines with other indentation still name the place, when they name only one. */
    @Test
    void theIndentationOfTheSnippetMayDiffer(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        // the snippet as a model composes it: the right lines, its own indentation
        JsonObject result = edit(dir, "- log:\n    message: \"two\"", "                    - log:\n"
                                                                      + "                        message: \"two and a half\"");

        assertThat(result.getString("status")).isEqualTo("edited");
        assertThat(Files.readString(dir.resolve("demo.camel.yaml"))).contains("message: \"two and a half\"")
                .contains("expression: \"$[?(@.sku == '${header.sku}')]\"");
    }

    /** CAMEL-24909: replacedLines counts the lines of the file that went, not the lines of a find with blanks. */
    @Test
    void replacedLinesCountsTheLinesOfTheFile(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        JsonObject result = edit(dir, "- log:\n    message: \"two\"\n\n", "                    - log:\n"
                                                                          + "                        message: \"two!\"\n");

        assertThat(result.getString("status")).isEqualTo("edited");
        assertThat(result.getInteger("replacedLines")).isEqualTo(2);
    }

    /** CAMEL-24909: a miss shows the lines the file has there, so the next attempt copies them. */
    @Test
    void aMissShowsTheLinesTheFileHasThere(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        // one line in common (CAMEL-25532 matches a snippet from memory on two or more)
        JsonObject result = edit(dir, "message: \"one\"\n    id: nope", "x");

        assertThat(result.getString("status")).isEqualTo("not-found");
        assertThat(result.getString("nearest")).contains("message: \"one\"");
        assertThat(result.getString("message")).contains("which has there");
    }

    @Test
    void aResultThatDoesNotValidateIsNotWritten(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        JsonObject result = edit(dir, "message: \"two\"", "mesage: \"two\"");

        assertThat(result.getString("status")).isEqualTo("invalid");
        assertThat(result.getString("message")).contains("The file was not changed");
        assertThat(Files.readString(dir.resolve("demo.camel.yaml"))).isEqualTo(ROUTE);
    }

    @Test
    void aFileThatDoesNotExistSaysToWriteIt(@TempDir Path dir) {
        assertThatThrownBy(() -> edit(dir, "x", "y"))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessageContaining("camel_write_file");
    }

    private static JsonObject edits(Path dir, String edits) {
        return AuthoringTools.editFile(new ToolContext(), dir, "demo.camel.yaml", null, null, edits);
    }

    /** CAMEL-25501: two places of the file changed in one call, written once, so it is never reloaded half done. */
    @Test
    void severalEditsAreAppliedInOrderAndWrittenOnce(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        JsonArray list = new JsonArray();
        list.add(change("message: \"one\"",
                "message: \"one\"\n        - to:\n            uri: direct:check"));
        list.add(change("message: \"two\"", "message: \"checked ${body}\""));
        JsonObject result = edits(dir, list.toJson());

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("edited");
        assertThat(result.getInteger("edits")).isEqualTo(2);
        assertThat(result.getInteger("editedAtLine")).isEqualTo(11);
        assertThat(((JsonArray) result.get("editedAtLines"))).containsExactly(11, 21);
        String after = Files.readString(dir.resolve("demo.camel.yaml"));
        assertThat(after).contains("uri: direct:check\n").contains("message: \"checked ${body}\"")
                .doesNotContain("message: \"two\"");
    }

    @Test
    void anEditThatMissesLeavesTheFileUnchangedAndSaysWhichOne(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        JsonArray list = new JsonArray();
        list.add(change("message: \"one\"", "message: \"uno\""));
        list.add(change("message: \"three\"", "message: \"tres\""));
        JsonObject result = edits(dir, list.toJson());

        assertThat(result.getString("status")).isEqualTo("not-found");
        assertThat(result.getInteger("edit")).isEqualTo(2);
        assertThat(result.getString("message")).startsWith("Edit 2 of 2: ")
                .endsWith("None of the edits was written, so the file is unchanged, also not edit 1, which matched: send"
                          + " all 2 edits again in one call, the text to find of each copied from the file as it is"
                          + " (fileWindow).");
        // the window is the file as it is, without edit 1 in it: a window with edit 1 made in it was read as edit 1
        // written, and only edit 2 was sent again (r21 of the local-model benchmark)
        assertThat(result.getString("fileWindow")).contains("message: \"one\"").doesNotContain("uno");
        assertThat(Files.readString(dir.resolve("demo.camel.yaml"))).isEqualTo(ROUTE);
    }

    /** A write of the content the file has: nothing is written, and the answer says so. */
    @Test
    void aWriteOfTheContentTheFileHasIsUnchanged(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("demo.camel.yaml");
        Files.writeString(file, ROUTE);
        java.nio.file.attribute.FileTime before = java.nio.file.attribute.FileTime.fromMillis(1_000_000L);
        Files.setLastModifiedTime(file, before);

        JsonObject result = AuthoringTools.writeFile(new ToolContext(), dir, "demo.camel.yaml", ROUTE, true);

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("unchanged");
        assertThat(result.getString("message")).startsWith("The file already has exactly this content, so nothing was"
                                                           + " written and nothing reloads.");
        assertThat(Files.getLastModifiedTime(file)).as("not written: no reload").isEqualTo(before);

        // an edit whose replacement is the text the file has
        JsonObject edit = edit(dir, "message: \"one\"", "message: \"one\"");
        assertThat(edit.getString("status")).as(edit.toJson()).isEqualTo("unchanged");
        assertThat(edit.getString("message")).startsWith("The edit leaves the file as it is");
        assertThat(Files.getLastModifiedTime(file)).isEqualTo(before);
    }

    @Test
    void editsSentAsAStringHoldingJsonAreRead(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        JsonArray list = new JsonArray();
        list.add(change("message: \"two\"", "message: \"deux\""));
        // a model that builds the list as a JSON string sends it encoded once more
        JsonObject result = edits(dir, Jsoner.serialize(list.toJson()));

        assertThat(result.getString("status")).isEqualTo("edited");
        assertThat(Files.readString(dir.resolve("demo.camel.yaml"))).contains("message: \"deux\"");
    }

    @Test
    void editsOfAnotherShapeSayWhatIsExpected(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        assertThatThrownBy(() -> edits(dir, "[\"message: two\"]"))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessageContaining("edits must be a list of {\"find\"");
        assertThatThrownBy(() -> AuthoringTools.editFile(new ToolContext(), dir, "demo.camel.yaml", null, null, null))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessageContaining("find is required");
    }

    @Test
    void theToolListsEditsAsAnArrayOfFindAndReplace() {
        JsonObject edits = (JsonObject) ((JsonObject) ToolRegistry.findTool("camel_edit_file").inputSchema()
                .get("properties")).get("edits");

        assertThat(edits.getString("type")).isEqualTo("array");
        JsonObject items = (JsonObject) edits.get("items");
        assertThat(((JsonObject) items.get("properties")).keySet()).containsExactly("find", "replace");
        assertThat(ToolRegistry.findTool("camel_edit_file").params())
                .noneMatch(p -> p.required() && (p.name().equals("find") || p.name().equals("replace")));
    }

    /** CAMEL-25501: the half-done edit is told, so the next change goes in one call. */
    @Test
    void sendingToADirectEndpointNoRouteConsumesGetsANote(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("demo.camel.yaml"), ROUTE);

        JsonObject half = edit(dir, "message: \"two\"", "message: \"two\"\n        - to:\n            uri: direct:ship");

        assertThat(half.getString("status")).isEqualTo("edited");
        JsonArray notes = (JsonArray) half.get("notes");
        assertThat(notes).hasSize(1);
        assertThat(notes.get(0).toString())
                .startsWith("direct:ship has no route consuming it yet").contains("camel_edit_file call with edits");
        assertThat(half.getString("message")).startsWith("Note: direct:ship has no route consuming it yet (see notes).");

        JsonArray list = new JsonArray();
        list.add(change("uri: direct:ship", "uri: direct:shipment"));
        list.add(change("message: \"one\"\n",
                "message: \"one\"\n\n- route:\n    id: shipment\n    from:\n      uri: direct:shipment\n"
                                              + "      steps:\n        - log:\n            message: shipped\n"));
        JsonObject whole = edits(dir, list.toJson());

        assertThat(whole.getString("status")).as(whole.toJson()).isEqualTo("edited");
        assertThat(whole.get("notes")).isNull();
        assertThat(whole.getString("message")).doesNotContain("Note:");
    }

    /** A JMS reply header set by hand, with nothing sent InOut: the write goes through, with a note in the answer. */
    @Test
    void aJmsReplyHeaderSetByHandIsANoteOfTheWrite(@TempDir Path dir) {
        String content = """
                - route:
                    from:
                      uri: jms:queue:stock
                      steps:
                        - setHeader:
                            name: JMSReplyTo
                            constant: orders
                        - setBody:
                            constant: reserved
                """;

        JsonObject result = AuthoringTools.writeFile(new ToolContext(), dir, "stock.camel.yaml", content, true);

        assertThat(result.getString("status")).as(result.toJson()).isNotEqualTo("invalid");
        JsonArray notes = (JsonArray) result.get("notes");
        assertThat(notes).hasSize(1);
        assertThat(notes.get(0).toString()).startsWith("Line 6: JMSReplyTo is set by hand")
                .contains("send with pattern: InOut on the to:");
        assertThat(result.getString("message"))
                .startsWith("Note: a JMS reply header is set by hand, and nothing is sent with pattern: InOut (see notes).");
    }

    /**
     * connect-service-jms-request-reply step 2 of the local-model benchmark (r23 to r26): asked to keep the order as
     * the body, the model sent it with pattern: InOut and logged the reply, and the order was gone. The edit goes
     * through, with a note that says how to keep the message.
     */
    @Test
    void aRequestReplyWhoseReplyReplacesTheMessageIsANoteOfTheEdit(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("jms-request-reply.camel.yaml"), """
                - route:
                    id: reserve-order
                    from:
                      uri: jms:queue:orders
                      steps:
                        - log:
                            message: "Reserving ${header.orderId}"
                """);

        JsonObject result = AuthoringTools.editFile(new ToolContext(), dir, "jms-request-reply.camel.yaml",
                "            message: \"Reserving ${header.orderId}\"",
                "            message: \"Reserving ${header.orderId}\"\n        - to:\n            uri: jms:queue:stock\n"
                                                                        + "            pattern: InOut\n        - log:\n"
                                                                        + "            message: \"Stock service answered for ${header.orderId}: ${body}\"");

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("edited");
        assertThat(((JsonArray) result.get("notes"))).singleElement().isEqualTo(
                "Line 8: after this request-reply (InOut) the body is the reply from stock, and the message that was sent"
                                                                                + " is gone. To keep the message as the body, add variableReceive: stockReply"
                                                                                + " to this to: and read the reply as ${variable.stockReply}.");
        assertThat(result.getString("message"))
                .startsWith("Note: after a request-reply (InOut) the body is the reply, not the message that was sent;"
                            + " variableReceive on the to: keeps the message (see notes).");

        // the reply in a variable, as the jms sample shows: no note
        JsonObject kept = AuthoringTools.editFile(new ToolContext(), dir, "jms-request-reply.camel.yaml",
                "            pattern: InOut", "            pattern: InOut\n            variableReceive: stockReply");
        assertThat(kept.getString("status")).as(kept.toJson()).isEqualTo("edited");
        assertThat(kept.get("notes")).as(kept.toJson()).isNull();
        assertThat(kept.getString("message")).doesNotContain("Note:");
    }

    /**
     * route-enrich-and-dedupe step 1 of the local-model benchmark (r30 to r35): asked to log the duplicates, the model
     * checked CamelDuplicateMessage under an idempotentConsumer that skips them, so no duplicate was ever logged
     * (CAMEL-27148). The write goes through, with a note that says to add skipDuplicate: false.
     */
    @Test
    void aDuplicateCheckThatADuplicateNeverReachesIsANoteOfTheWrite(@TempDir Path dir) throws IOException {
        String route = """
                - beans:
                    - name: orderRepo
                      type: org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository
                - route:
                    id: incoming-orders
                    from:
                      uri: file
                      parameters:
                        directoryName: orders
                        noop: true
                      steps:
                        - unmarshal:
                            json: {}
                        - idempotentConsumer:
                            expression:
                              simple: "${body[orderId]}"
                            idempotentRepository: orderRepo
                            steps:
                              - choice:
                                  when:
                                    - expression:
                                        simple: "${exchangeProperty.CamelDuplicateMessage} == true"
                                      steps:
                                        - log:
                                            message: "Order ${body[orderId]} is a duplicate, skipped"
                                  otherwise:
                                    steps:
                                      - log:
                                          message: "Order ${body[orderId]} accepted"
                """;

        JsonObject result = AuthoringTools.writeFile(new ToolContext(), dir, "enrich-and-dedupe.camel.yaml", route, true);

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("created");
        assertThat(((JsonArray) result.get("notes"))).singleElement().asString()
                .startsWith("Line 14: this idempotentConsumer skips a duplicate");
        assertThat(result.getString("message"))
                .startsWith("Note: an idempotentConsumer skips duplicates, so a check of CamelDuplicateMessage in its steps"
                            + " is never true; skipDuplicate: false lets a duplicate reach them (see notes).");

        // skipDuplicate: false as the note gives it: the write is valid, with no note
        JsonObject fixed = AuthoringTools.writeFile(new ToolContext(), dir, "enrich-and-dedupe.camel.yaml",
                route.replace("idempotentRepository: orderRepo",
                        "idempotentRepository: orderRepo\n" + " ".repeat(12) + "skipDuplicate: false"),
                true);
        assertThat(fixed.getString("status")).as(fixed.toJson()).isEqualTo("overwritten");
        assertThat(fixed.get("notes")).as(fixed.toJson()).isNull();
        assertThat(fixed.getString("message")).doesNotContain("Note:");
    }

    /**
     * connect-file-processing step 1 of the local-model benchmark (r24, r25): asked to move the processed files to
     * done, the model added a to: done, which copies each file while the consumer still moves it to .camel. The edit
     * goes through, with a note that says how to move the file.
     */
    @Test
    void aCopyOfTheFilesAConsumerMovesIsANoteOfTheEdit(@TempDir Path dir) throws IOException {
        String route = """
                - route:
                    id: invoices
                    from:
                      uri: file
                      parameters:
                        directoryName: inbox
                        sortBy: "file:name"
                      steps:
                        - log:
                            message: "Received ${file:name}"
                """;
        Files.writeString(dir.resolve("file-processing.camel.yaml"), route);

        JsonObject result = AuthoringTools.editFile(new ToolContext(), dir, "file-processing.camel.yaml",
                "message: \"Received ${file:name}\"",
                "message: \"Received ${file:name}\"\n        - to:\n            uri: file\n            parameters:\n"
                                                      + "              directoryName: done");

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("edited");
        assertThat(((JsonArray) result.get("notes"))).singleElement().asString()
                .startsWith("Line 11: this to: writes a copy of each file to done, while the file consumer still moves"
                            + " the file itself to inbox/.camel after the route (its default).")
                .contains("add move: done under parameters: of the from:");
        assertThat(result.getString("message"))
                .startsWith("Note: a to: writes a copy of each file, while the file consumer still moves the file to"
                            + " .camel (see notes).");

        // move: done on the consumer, as the step asks: no note
        JsonObject moved = AuthoringTools.writeFile(new ToolContext(), dir, "file-processing.camel.yaml",
                route.replace("sortBy: \"file:name\"", "sortBy: \"file:name\"\n        move: done"), true);
        assertThat(moved.get("notes")).as(moved.toJson()).isNull();
    }

    /**
     * route-batch-file step 2 of the local-model benchmark (r32): asked to append each line that cannot be read to
     * rejects/<file name>, one per line, the model wrote fileExist Append with nothing between the lines, and the lines
     * ran together. The write goes through, with a note that says what to add.
     */
    @Test
    void anAppendWithNothingBetweenTheMessagesIsANoteOfTheWrite(@TempDir Path dir) {
        String route = """
                - route:
                    id: settlement
                    from:
                      uri: file
                      parameters:
                        directoryName: inbox
                        move: done
                      steps:
                        - split:
                            expression:
                              tokenize:
                                token: "\\n"
                                skipFirst: true
                            streaming: true
                            steps:
                              - doTry:
                                  steps:
                                    - setVariable:
                                        name: amount
                                        expression:
                                          simple:
                                            expression: "${body}"
                                            resultType: java.math.BigDecimal
                                  doCatch:
                                    - exception:
                                        - java.lang.Exception
                                      steps:
                                        - to:
                                            uri: file
                                            parameters:
                                              directoryName: rejects
                                              fileName: "${file:name}"
                                              fileExist: Append
                """;

        JsonObject result = AuthoringTools.writeFile(new ToolContext(), dir, "batch-file.camel.yaml", route, true);

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("created");
        assertThat(((JsonArray) result.get("notes"))).singleElement().isEqualTo(
                "Line 28: fileExist Append adds each message right after the one before, with nothing between them. To"
                                                                                + " write one message per line, add appendChars: \"\\\\n\" under parameters: of"
                                                                                + " this to:, which writes a line break after each message.");
        assertThat(result.getString("message"))
                .startsWith("Note: fileExist Append adds the messages to the file with nothing between them; appendChars on"
                            + " the to: adds a line break after each (see notes).");

        // appendChars as the note gives it: the write is valid, with no note
        JsonObject fixed = AuthoringTools.writeFile(new ToolContext(), dir, "batch-file.camel.yaml",
                route.replace("fileExist: Append", "fileExist: Append\n" + " ".repeat(30) + "appendChars: \"\\\\n\""), true);
        assertThat(fixed.getString("status")).as(fixed.toJson()).isEqualTo("overwritten");
        assertThat(fixed.get("notes")).as(fixed.toJson()).isNull();
        assertThat(fixed.getString("message")).doesNotContain("Note:");

        // a toD with ${...} and %5Cn, as the note gives it for a toD: valid, with no note
        String toD = route.replace("""
                - to:
                    uri: file
                    parameters:
                      directoryName: rejects
                      fileName: "${file:name}"
                      fileExist: Append
                """.indent(24), """
                - toD:
                    uri: file:rejects
                    parameters:
                      fileName: "${file:name}"
                      fileExist: Append
                      appendChars: "%5Cn"
                """.indent(24));
        assertThat(toD).contains("- toD:");
        JsonObject dynamic = AuthoringTools.writeFile(new ToolContext(), dir, "batch-file.camel.yaml", toD, true);
        assertThat(dynamic.getString("status")).as(dynamic.toJson()).isEqualTo("overwritten");
        assertThat(dynamic.get("notes")).as(dynamic.toJson()).isNull();
    }

    /**
     * run-nightly-report step 4 of the local-model benchmark (r24, r25): asked to change the schedule, the model wrote
     * the cron in the route over {{report.schedule}}, and application.properties kept the old one, unused.
     */
    @Test
    void aLiteralOverAPlaceholderIsANoteOfTheEdit(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("nightly-report.camel.yaml"), """
                - route:
                    id: nightly-report
                    from:
                      uri: cron
                      parameters:
                        name: report
                        schedule: "{{report.schedule}}"
                      steps:
                        - log:
                            message: "Inventory report: {{inventory.tshirt}} T-shirts and {{inventory.mug}} mugs"
                """);
        Files.writeString(dir.resolve("application.properties"),
                "report.schedule=0/10 * * * * ?\ninventory.tshirt=120\ninventory.mug=45\n");

        JsonObject result = AuthoringTools.editFile(new ToolContext(), dir, "nightly-report.camel.yaml",
                "        schedule: \"{{report.schedule}}\"", "        schedule: \"0 0 2 * * ?\"");

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("edited");
        assertThat(((JsonArray) result.get("notes"))).singleElement().isEqualTo(
                "report.schedule in application.properties is no longer used by any route. To change the schedule,"
                                                                                + " change report.schedule in application.properties and keep"
                                                                                + " {{report.schedule}} in the route.");
        // r26: a note at the end of the answer was repeated by the model, which then ended the step; what to do comes
        // first now
        assertThat(result.getString("message"))
                .startsWith("Use {{report.schedule}} again on line 7, and set report.schedule=0 0 2 * * ? in"
                            + " application.properties: the property is now unused, as line 7 has its own value. An"
                            + " integration running the file")
                .doesNotContain("Note:");

        // the right change is in application.properties: the route keeps its placeholder, and has no note
        JsonObject back = AuthoringTools.editFile(new ToolContext(), dir, "nightly-report.camel.yaml",
                "        schedule: \"0 0 2 * * ?\"", "        schedule: \"{{report.schedule}}\"");
        assertThat(back.get("notes")).as(back.toJson()).isNull();
    }

    private static JsonObject change(String find, String replace) {
        JsonObject jo = new JsonObject();
        jo.put("find", find);
        jo.put("replace", replace);
        return jo;
    }
}
