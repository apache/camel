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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class TransformTabTest {

    private MonitorContext ctx;
    private final List<TransformRun.Request> asked = new CopyOnWriteArrayList<>();

    @TempDir
    Path dir;

    @BeforeEach
    void setUp() {
        ctx = new MonitorContext(new AtomicReference<>(List.of()), new AtomicReference<>(List.of()));
    }

    @AfterEach
    void tearDown() {
        ctx.backgroundExecutor.shutdownNow();
    }

    /** A tab whose evaluation echoes the request: the script in upper case, as text. */
    private TransformTab echoTab() {
        return new TransformTab(ctx, request -> {
            asked.add(request);
            JsonObject answer = new JsonObject();
            answer.put("status", "ok");
            answer.put("result", request.script().toUpperCase() + " on " + request.sample());
            answer.put("resultClass", "java.lang.String");
            return answer;
        });
    }

    private static void type(TransformTab tab, String text) {
        for (char c : text.toCharArray()) {
            tab.handleKeyEvent(KeyEvent.ofChar(c));
        }
    }

    private static String text(List<Line> lines) {
        return lines.stream()
                .map(l -> l.spans().stream().map(Span::content).collect(Collectors.joining()))
                .collect(Collectors.joining("\n"));
    }

    @Test
    void theScriptRunsOnTheSampleAsTheUserTypes() {
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "hello");
        assertThat(tab.focus()).isEqualTo(TransformTab.Pane.SCRIPT);

        type(tab, "${body}");

        await().atMost(10, TimeUnit.SECONDS).until(() -> tab.run().answer() != null && !tab.run().isRunning());
        assertThat(tab.run().answer().getString("result")).isEqualTo("${BODY} on hello");
        // the script runs once the user stops typing, not on every key
        assertThat(asked).extracting(TransformRun.Request::script).doesNotContain("$", "${", "${b");
        assertThat(asked.get(asked.size() - 1)).isEqualTo(new TransformRun.Request("simple", "${body}", "hello"));
    }

    @Test
    void anAnswerToAnOlderScriptIsDropped() throws Exception {
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TransformTab tab = new TransformTab(ctx, request -> {
            if ("old".equals(request.script())) {
                firstStarted.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            JsonObject answer = new JsonObject();
            answer.put("status", "ok");
            answer.put("result", request.script());
            return answer;
        });
        tab.setInputValue("script", "old");
        assertThat(firstStarted.await(10, TimeUnit.SECONDS)).isTrue();
        tab.setInputValue("script", "new");
        release.countDown();

        await().atMost(10, TimeUnit.SECONDS).until(() -> !tab.run().isRunning());
        assertThat(tab.run().answer().getString("result")).isEqualTo("new");
    }

    @Test
    void ctrlLeftAndRightPickTheLanguage() {
        TransformTab tab = echoTab();
        assertThat(tab.language()).isEqualTo("simple");

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.RIGHT, KeyModifiers.CTRL));
        assertThat(tab.language()).isEqualTo("jsonpath");
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.LEFT, KeyModifiers.CTRL));
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.LEFT, KeyModifiers.CTRL));
        assertThat(tab.language()).isEqualTo("groovy");

        assertThat(tab.setInputValue("language", "jq")).isTrue();
        assertThat(tab.language()).isEqualTo("jq");
        assertThat(tab.setInputValue("language", "cobol")).isFalse();
        assertThat(tab.language()).isEqualTo("jq");
    }

    @Test
    void tabMovesTheFocusThroughThePanes() {
        TransformTab tab = echoTab();
        assertThat(tab.focus()).isEqualTo(TransformTab.Pane.SCRIPT);
        assertThat(tab.isTextInputActive()).isTrue();

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB));
        assertThat(tab.focus()).isEqualTo(TransformTab.Pane.AFTER);
        // the output is not typed into, so the global keys work there
        assertThat(tab.isTextInputActive()).isFalse();

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB));
        assertThat(tab.focus()).isEqualTo(TransformTab.Pane.BEFORE);
        type(tab, "abc");
        assertThat(tab.getTableDataAsJson().getString("sample")).isEqualTo("abc");

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.SHIFT));
        assertThat(tab.focus()).isEqualTo(TransformTab.Pane.AFTER);
    }

    @Test
    void aPasteInTheOutputIsASample() {
        TransformTab tab = echoTab();
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB));

        assertThat(tab.handlePaste("{\"id\": 1}")).isTrue();

        assertThat(tab.focus()).isEqualTo(TransformTab.Pane.BEFORE);
        assertThat(tab.getTableDataAsJson().getString("sample")).isEqualTo("{\"id\": 1}");
    }

    @Test
    void ctrlFIsTheTabsOwn() {
        TransformTab tab = echoTab();
        assertThat(tab.claimsKey(KeyEvent.ofChar('f', KeyModifiers.CTRL))).isTrue();
        assertThat(tab.claimsKey(KeyEvent.ofChar('l', KeyModifiers.CTRL))).isFalse();
    }

    @Test
    void aSampleIsLoadedFromAFile() throws Exception {
        Path file = dir.resolve("order.json");
        Files.writeString(file, "{\"id\": 7}");
        TransformTab tab = echoTab();
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB));
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB));

        tab.loadSample(file);

        JsonObject data = tab.getTableDataAsJson();
        assertThat(data.getString("sample")).isEqualTo("{\"id\": 7}");
        assertThat(data.getString("sampleFile")).isEqualTo("order.json");
        assertThat(tab.focus()).isEqualTo(TransformTab.Pane.SCRIPT);
        assertThat(TuiTestHelper.renderToString(tab, 120, 36)).contains("Before · order.json", "sample order.json");

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.SHIFT));
        type(tab, " ");
        assertThat(tab.getTableDataAsJson().getString("sampleFile")).isEqualTo("order.json (edited)");
    }

    @Test
    void aFileTooLargeForASampleIsNotLoaded() throws Exception {
        Path file = dir.resolve("big.csv");
        Files.write(file, new byte[(int) TransformTab.MAX_SAMPLE_BYTES + 1]);
        TransformTab tab = echoTab();

        tab.loadSample(file);

        JsonObject data = tab.getTableDataAsJson();
        assertThat(data.getString("sample")).isEmpty();
        assertThat(data.getString("notice")).startsWith("big.csv is ").contains("too large for a sample");
    }

    @Test
    void theThreePanesAreSideBySideInAWideTerminal() {
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "hello");
        tab.setInputValue("script", "${body}");
        await().atMost(10, TimeUnit.SECONDS).until(() -> tab.run().answer() != null && !tab.run().isRunning());

        String screen = TuiTestHelper.renderToString(tab, 120, 36);

        String[] rows = screen.split("\n");
        assertThat(rows[1]).contains("Before", "Script · simple", "After · ");
        assertThat(screen).contains("${BODY} on hello", "→ java.lang.String", "in a local scratch context");
    }

    @Test
    void theScriptIsAStripOnTopInASmallTerminal() {
        TransformTab tab = echoTab();

        String screen = TuiTestHelper.renderToString(tab, 80, 24);

        String[] rows = screen.split("\n");
        assertThat(rows[1]).contains("Script · simple").doesNotContain("Before");
        assertThat(rows[4]).contains("Before", "After");
    }

    @Test
    void theOutputShowsItsClassShapeAndNotes() {
        JsonObject answer = new JsonObject();
        answer.put("status", "ok");
        answer.put("result", Map.of("id", 7));
        answer.put("resultClass", "java.util.LinkedHashMap");
        answer.put("resultShape", "Map of 1 key: id");
        answer.put("note", "the body is JSON text");
        answer.put("evaluatedIn", "the running integration (pid 42)");

        String text = text(TransformRun.afterLines(answer, false));

        assertThat(text).contains("{\n  \"id\": 7\n}", "→ java.util.LinkedHashMap · Map of 1 key: id",
                "note: the body is JSON text", "ran in the running integration (pid 42)");
    }

    @Test
    void theOutputOfAnErrorIsTheSyntaxErrorAndItsHint() {
        JsonObject answer = new JsonObject();
        answer.put("status", "error");
        answer.put("error", "evaluation failed");
        answer.put("syntaxError", "Unknown function: bodyy");
        answer.put("hint", "did you mean body");

        String text = text(TransformRun.afterLines(answer, false));

        assertThat(text).contains("Unknown function: bodyy", "hint: did you mean body").doesNotContain("evaluation failed");
        assertThat(text(TransformRun.afterLines(null, true))).contains("Write a script");
    }

    @Test
    void jsonTextIsPrettyPrinted() {
        assertThat(TransformRun.output("[1,2]")).isEqualTo("[\n  1,\n  2\n]");
        assertThat(TransformRun.output("[not json")).isEqualTo("[not json");
        assertThat(TransformRun.output(null)).isEqualTo("null");
    }

    @Test
    void anAgentReadsTheScreen() {
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "hello");
        tab.setInputValue("expression", "${body}");
        await().atMost(10, TimeUnit.SECONDS).until(() -> tab.run().answer() != null && !tab.run().isRunning());

        JsonObject data = tab.getTableDataAsJson();

        assertThat(data.getString("language")).isEqualTo("simple");
        assertThat(data.getString("script")).isEqualTo("${body}");
        JsonObject answer = data.getMap("answer");
        assertThat(answer.getString("result")).isEqualTo("${BODY} on hello");
        List<String> languages = data.getCollection("languages");
        assertThat(languages).containsExactlyElementsOf(TransformRun.LANGUAGES);
    }

    @Test
    void theFooterNamesTheKeys() {
        List<Span> spans = new ArrayList<>();
        echoTab().renderFooter(spans);

        String footer = spans.stream().map(Span::content).collect(Collectors.joining());

        assertThat(footer).contains("Tab", "pane", "F5", "run", "language", "Ctrl+F", "sample file");
    }

    @Test
    void withoutAnIntegrationTheScriptRunsInALocalScratchContext() {
        TransformTab tab = new TransformTab(ctx);
        tab.setInputValue("sample", "hello");
        tab.setInputValue("script", "${body.toUpperCase()}");

        await().atMost(30, TimeUnit.SECONDS).until(() -> tab.run().answer() != null && !tab.run().isRunning());

        JsonObject answer = tab.run().answer();
        assertThat(answer.getString("status")).as(answer.toJson()).isEqualTo("ok");
        assertThat(answer.getString("result")).isEqualTo("HELLO");
        assertThat(answer.getString("evaluatedIn")).startsWith("a local scratch context");
    }
}
