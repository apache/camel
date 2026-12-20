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
import java.util.concurrent.CompletableFuture;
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
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class TransformTabTest {

    private MonitorContext ctx;
    private final List<String> asked = new CopyOnWriteArrayList<>();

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

    /**
     * A tab whose evaluation echoes what it was asked: the input, a bar, and the script in upper case. A script that
     * says fail fails.
     */
    private TransformTab echoTab() {
        return new TransformTab(ctx, (step, input, headers, variables) -> {
            asked.add(step.kind() + ":" + step.script());
            JsonObject answer = new JsonObject();
            if (step.script().contains("fail")) {
                answer.put("status", "error");
                answer.put("error", "it failed");
                return answer;
            }
            answer.put("status", "ok");
            answer.put("result", input + "|" + step.script().toUpperCase());
            answer.put("resultClass", "java.lang.String");
            return answer;
        });
    }

    private static void type(TransformTab tab, String text) {
        for (char c : text.toCharArray()) {
            tab.handleKeyEvent(KeyEvent.ofChar(c));
        }
    }

    private static void ctrl(TransformTab tab, KeyCode code) {
        tab.handleKeyEvent(KeyEvent.ofKey(code, KeyModifiers.CTRL));
    }

    private static void ctrl(TransformTab tab, char c) {
        tab.handleKeyEvent(KeyEvent.ofChar(c, KeyModifiers.CTRL));
    }

    private static void ran(TransformTab tab) {
        await().atMost(10, TimeUnit.SECONDS).until(() -> !tab.run().isRunning());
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

        await().atMost(10, TimeUnit.SECONDS).until(() -> tab.run().answer(0) != null && !tab.run().isRunning());
        assertThat(tab.run().answer(0).getString("result")).isEqualTo("hello|${BODY}");
        // the script runs once the user stops typing, not on every key
        assertThat(asked).doesNotContain("simple:$", "simple:${", "simple:${b").endsWith("simple:${body}");
    }

    @Test
    void anAnswerToOlderStepsIsDropped() throws Exception {
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TransformTab tab = new TransformTab(ctx, (step, input, headers, variables) -> {
            if ("old".equals(step.script())) {
                firstStarted.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            JsonObject answer = new JsonObject();
            answer.put("status", "ok");
            answer.put("result", step.script());
            return answer;
        });
        tab.setInputValue("script", "old");
        assertThat(firstStarted.await(10, TimeUnit.SECONDS)).isTrue();
        tab.setInputValue("script", "new");
        release.countDown();

        ran(tab);
        assertThat(tab.run().answer(0).getString("result")).isEqualTo("new");
    }

    @Test
    void theStepsRunInOrderEachOnTheOutputOfTheOneBefore() {
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "in");

        assertThat(tab.setInputValue("steps", """
                [{"kind": "unmarshal", "script": "csv"}, {"kind": "groovy", "script": "g"},
                 {"kind": "marshal", "script": "json"}]""")).isTrue();
        ran(tab);

        assertThat(tab.run().answer(2).getString("result")).isEqualTo("in|CSV|G|JSON");
        assertThat(tab.run().input(0)).isEqualTo("in");
        assertThat(tab.run().input(2)).isEqualTo("in|CSV|G");
        JsonObject data = tab.getTableDataAsJson();
        assertThat(data.getInteger("step")).isEqualTo(1);
        List<JsonObject> steps = data.getCollection("steps");
        assertThat(steps).extracting(s -> s.getString("kind")).containsExactly("unmarshal", "groovy", "marshal");
        JsonObject second = steps.get(1).getMap("answer");
        assertThat(second.getString("result")).isEqualTo("in|CSV|G");
    }

    @Test
    void aFailedStepStopsTheStepsAfterIt() {
        TransformTab tab = echoTab();
        tab.setInputValue("steps", "[{\"script\": \"a\"}, {\"script\": \"fail\"}, {\"script\": \"c\"}]");
        ran(tab);

        assertThat(tab.run().answer(1).getString("status")).isEqualTo("error");
        assertThat(tab.run().answer(2)).isNull();
        assertThat(asked).doesNotContain("simple:c");

        tab.setInputValue("step", "3");
        String screen = TuiTestHelper.renderToString(tab, 120, 36);
        assertThat(screen).contains("Step 2 failed: see its After", "Not run: step 2 failed",
                "simple ✓ › simple ✗ › [simple]");
    }

    @Test
    void aStepWithoutAScriptPassesItsInputOn() {
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "in");
        tab.setInputValue("steps", "[{\"script\": \"a\"}, {\"kind\": \"jq\"}, {\"script\": \"c\"}]");
        ran(tab);

        assertThat(tab.run().answer(1)).isNull();
        assertThat(tab.run().answer(2).getString("result")).isEqualTo("in|A|C");
    }

    @Test
    void ctrlNAddsAStepAndCtrlDRemovesIt() {
        TransformTab tab = echoTab();
        tab.steps().setKind("unmarshal");
        type(tab, "csv");

        ctrl(tab, 'n');

        // after an unmarshal comes a script, mostly
        assertThat(tab.steps().size()).isEqualTo(2);
        assertThat(tab.steps().selectedIndex()).isEqualTo(1);
        assertThat(tab.steps().selected().kind()).isEqualTo("simple");

        // an empty step goes at once
        ctrl(tab, 'd');
        assertThat(tab.steps().size()).isEqualTo(1);

        // a step with a script needs Ctrl+D twice
        ctrl(tab, 'n');
        type(tab, "${body}");
        ctrl(tab, 'd');
        assertThat(tab.steps().size()).isEqualTo(2);
        assertThat(tab.getTableDataAsJson().getString("notice")).isEqualTo("Ctrl+D again removes step 2 (simple)");
        ctrl(tab, 'd');
        assertThat(tab.steps().size()).isEqualTo(1);

        // the only step stays
        ctrl(tab, 'd');
        assertThat(tab.steps().size()).isEqualTo(1);
        assertThat(tab.getTableDataAsJson().getString("notice")).startsWith("The only step");
    }

    @Test
    void anotherKeyBetweenTwoCtrlDKeepsTheStep() {
        TransformTab tab = echoTab();
        ctrl(tab, 'n');
        type(tab, "x");
        ctrl(tab, 'd');
        type(tab, "y");
        ctrl(tab, 'd');

        assertThat(tab.steps().size()).isEqualTo(2);
    }

    @Test
    void ctrlLeftAndRightSelectTheStepAndCtrlUpAndDownItsKind() {
        TransformTab tab = echoTab();
        tab.setInputValue("steps", "[{\"kind\": \"simple\"}, {\"kind\": \"groovy\"}]");

        ctrl(tab, KeyCode.RIGHT);
        assertThat(tab.steps().selectedIndex()).isEqualTo(1);
        ctrl(tab, KeyCode.RIGHT);
        assertThat(tab.steps().selectedIndex()).isEqualTo(1);

        ctrl(tab, KeyCode.DOWN);
        assertThat(tab.steps().selected().kind()).isEqualTo("unmarshal");
        ctrl(tab, KeyCode.DOWN);
        ctrl(tab, KeyCode.DOWN);
        assertThat(tab.steps().selected().kind()).isEqualTo("simple");
        ctrl(tab, KeyCode.UP);
        assertThat(tab.steps().selected().kind()).isEqualTo("marshal");

        ctrl(tab, KeyCode.LEFT);
        assertThat(tab.steps().selectedIndex()).isZero();
        assertThat(tab.setInputValue("kind", "jq")).isTrue();
        assertThat(tab.steps().selected().kind()).isEqualTo("jq");
        assertThat(tab.setInputValue("kind", "cobol")).isFalse();
        assertThat(tab.setInputValue("step", "7")).isFalse();
        assertThat(tab.setInputValue("steps", "[{\"kind\": \"cobol\"}]")).isFalse();
        assertThat(tab.getTableDataAsJson().getString("notice")).contains("not cobol");
    }

    @Test
    void beforeOfALaterStepIsTheOutputOfTheOneBefore() {
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "in");
        tab.setInputValue("steps", "[{\"kind\": \"unmarshal\", \"script\": \"csv\"}, {\"script\": \"b\"}]");
        ran(tab);

        ctrl(tab, KeyCode.RIGHT);
        String screen = TuiTestHelper.renderToString(tab, 120, 36);

        assertThat(screen).contains("Before · from step 1", "in|CSV", "Step 2 of 2 · simple",
                "unmarshal csv ✓ › [simple] ✓");
        // read, not typed into
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.SHIFT));
        assertThat(tab.focus()).isEqualTo(TransformTab.Pane.BEFORE);
        assertThat(tab.isTextInputActive()).isFalse();
        type(tab, "x");
        assertThat(tab.getTableDataAsJson().getString("sample")).isEqualTo("in");
        assertThat(tab.getTableDataAsJson().getString("notice")).startsWith("Before is the output of step 1");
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
    void aPasteOutsideTheScriptIsASample() {
        TransformTab tab = echoTab();
        tab.setInputValue("steps", "[{\"script\": \"a\"}, {\"script\": \"b\"}]");
        tab.setInputValue("step", "2");
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB));

        assertThat(tab.handlePaste("{\"id\": 1}")).isTrue();

        assertThat(tab.focus()).isEqualTo(TransformTab.Pane.BEFORE);
        assertThat(tab.steps().selectedIndex()).isZero();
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

    /** A message of History or Errors is the sample, and its headers and variables go to the steps (CAMEL-28610). */
    /** Shift+F8 asks the AI to fix the selected step, with its input, script and error (CAMEL-28614). */
    @Test
    void shiftF8AsksTheAiToFixTheStep() {
        List<String> questions = new CopyOnWriteArrayList<>();
        ctx.askAiCallback = new MonitorContext.AskAi() {
            @Override
            public void fixProblem(Path file, int line, String problem, String lineText) {
            }

            @Override
            public void ask(String question) {
                questions.add(question);
            }
        };
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "hello");
        tab.setInputValue("script", "fail here");
        ran(tab);
        List<Span> footer = new ArrayList<>();
        tab.renderFooter(footer);
        assertThat(footer.stream().map(Span::content).collect(Collectors.joining())).contains("Shift+F8", "fix with AI");

        assertThat(ctx.transformFixOffered).isFalse();

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.F8, KeyModifiers.SHIFT));

        // from now on the AI panel offers the tool that hands the fix back
        assertThat(ctx.transformFixOffered).isTrue();

        assertThat(questions).singleElement().satisfies(q -> assertThat(q).contains(
                "Fix the script of step 1", "an expression in the simple language", "Its input:\n```\nhello\n```",
                "The script now:\n```\nfail here\n```", "It fails: it failed", "camel_eval_expression",
                "tui_transform_script with step=1"));
    }

    /** In confirm mode the AI's fix shows as a diff of the script: Enter applies it, and the AI gets the new answer. */
    /** F7 shows in After what the step changed, and F7 again its output. */
    @Test
    void f7ShowsWhatTheStepChanged() {
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "hello");
        tab.setInputValue("script", "${body}");
        ran(tab);
        List<Span> footer = new ArrayList<>();
        tab.renderFooter(footer);
        assertThat(footer.stream().map(Span::content).collect(Collectors.joining())).contains("F7", "diff");

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.F7));

        String screen = TuiTestHelper.renderToString(tab, 120, 36);
        assertThat(screen).contains("After · diff with Before +1 -1", "- hello", "+ hello|${BODY}");
        JsonObject diff = tab.getTableDataAsJson().getMap("diff");
        assertThat(diff.getString("summary")).isEqualTo("+1 -1");
        assertThat(diff.getInteger("step")).isEqualTo(1);

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.F7));

        assertThat(TuiTestHelper.renderToString(tab, 120, 36)).doesNotContain("diff with Before").contains("hello|${BODY}");
        assertThat(tab.getTableDataAsJson().get("diff")).isNull();
    }

    @Test
    void theAiFixIsAppliedOnceTheUserConfirmsTheDiff() throws Exception {
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "hello");
        tab.setInputValue("script", "fail here");
        ran(tab);

        CompletableFuture<JsonObject> result = CompletableFuture.supplyAsync(
                () -> tab.proposeFix(1, "${body}", McpFacade.WriteMode.CONFIRM));
        await().atMost(10, TimeUnit.SECONDS).until(() -> {
            String screen = TuiTestHelper.renderToString(tab, 150, 34);
            return screen.contains("AI fixes the script of step 1");
        });
        JsonObject pending = tab.getTableDataAsJson().getMap("pendingFix");
        assertThat(pending.getString("script")).isEqualTo("${body}");
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.ENTER));

        JsonObject answer = result.get(10, TimeUnit.SECONDS);
        assertThat(answer.getString("status")).isEqualTo("applied");
        JsonObject stepAnswer = answer.getMap("answer");
        assertThat(stepAnswer.getString("result")).isEqualTo("hello|${BODY}");
        assertThat(tab.steps().selected().script().text()).isEqualTo("${body}");
    }

    @Test
    void theAiFixTheUserRejectsChangesNothing() throws Exception {
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "hello");
        tab.setInputValue("script", "fail here");
        ran(tab);

        CompletableFuture<JsonObject> result = CompletableFuture.supplyAsync(
                () -> tab.proposeFix(1, "${body}", McpFacade.WriteMode.CONFIRM));
        await().atMost(10, TimeUnit.SECONDS).until(() -> {
            TuiTestHelper.renderToString(tab, 150, 34);
            return tab.getTableDataAsJson().get("pendingFix") != null;
        });
        tab.handleEscape();

        assertThat(result.get(10, TimeUnit.SECONDS).getString("status")).isEqualTo("rejected");
        assertThat(tab.steps().selected().script().text()).isEqualTo("fail here");
        // a step that does not exist is no fix
        assertThat(tab.proposeFix(3, "x", McpFacade.WriteMode.AUTO).getString("status")).isEqualTo("error");
    }

    /** In live mode the AI's fix is typed into the script pane; auto applies it at once. */
    @Test
    void theAiFixIsTypedInLiveModeAndAppliedInAutoMode() throws Exception {
        TransformTab tab = echoTab();
        tab.setInputValue("steps", "[{\"script\": \"fail one\"}, {\"script\": \"fail two\"}]");
        tab.setInputValue("sample", "hello");
        ran(tab);

        CompletableFuture<JsonObject> live = CompletableFuture.supplyAsync(
                () -> tab.proposeFix(2, "${body} two", McpFacade.WriteMode.LIVE));
        await().atMost(20, TimeUnit.SECONDS).until(() -> {
            TuiTestHelper.renderToString(tab, 150, 34);
            return live.isDone();
        });
        assertThat(live.get().getString("status")).isEqualTo("applied");
        assertThat(tab.steps().selectedIndex()).isEqualTo(1);
        assertThat(tab.steps().selected().script().text()).isEqualTo("${body} two");

        CompletableFuture<JsonObject> auto = CompletableFuture.supplyAsync(
                () -> tab.proposeFix(1, "${body} one", McpFacade.WriteMode.AUTO));
        await().atMost(10, TimeUnit.SECONDS).until(() -> {
            TuiTestHelper.renderToString(tab, 150, 34);
            return auto.isDone();
        });
        assertThat(auto.get().getString("status")).isEqualTo("applied");
        assertThat(tab.steps().get(0).script().text()).isEqualTo("${body} one");
    }

    /** Ctrl+S writes the steps into the route of the message, once Enter confirms the diff (CAMEL-28613). */
    @Test
    void ctrlSWritesTheStepsIntoTheRouteOfTheMessage() throws Exception {
        Path route = dir.resolve("orders.camel.yaml");
        String yaml = """
                - route:
                    from:
                      uri: timer:orders
                      steps:
                        - log:
                            message: "${body}"
                """;
        Files.writeString(route, yaml);
        TransformTab tab = echoTab();
        tab.setInputValue("steps", "[{\"kind\": \"simple\", \"script\": \"${body}\"}]");
        TransformRoute.Place place = new TransformRoute.Place(
                "orders.camel.yaml:5", "route1", "log1", false,
                dir.toString());
        tab.trySample(new TransformRun.Sample("hello", Map.of(), Map.of(), "history route1/log1", null, place));
        ran(tab);
        List<Span> footer = new ArrayList<>();
        tab.renderFooter(footer);
        assertThat(footer.stream().map(Span::content).collect(Collectors.joining())).contains("Ctrl+S", "write to route");

        ctrl(tab, 's');

        JsonObject pending = tab.getTableDataAsJson().getMap("pendingWrite");
        assertThat(pending.getInteger("line")).isEqualTo(5);
        assertThat(TuiTestHelper.renderToString(tab, 150, 34))
                .contains("Write 1 step into orders.camel.yaml before log1 (line 5)", "+ ", "- setBody:");
        // Esc cancels: nothing is written
        tab.handleEscape();
        assertThat(tab.getTableDataAsJson().get("pendingWrite")).isNull();
        assertThat(Files.readString(route)).isEqualTo(yaml);

        ctrl(tab, 's');
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.ENTER));

        assertThat(Files.readString(route)).contains("""
                      steps:
                        - setBody:
                            expression:
                              simple:
                                expression: "${body}"
                        - log:
                """);
    }

    @Test
    void ctrlSSaysWhyTheStepsCannotBeWritten() {
        TransformTab tab = echoTab();
        tab.setInputValue("sample", "hello");
        tab.setInputValue("script", "x");
        ran(tab);

        ctrl(tab, 's');
        // a typed sample has no place in a route
        assertThat(tab.getTableDataAsJson().getString("notice")).contains("take one with t in History or Errors");

        TransformRoute.Place place = new TransformRoute.Place("orders.camel.yaml:5", "r", "n", false, dir.toString());
        tab.trySample(new TransformRun.Sample("hello", Map.of(), Map.of(), "history r/n", null, place));
        tab.setInputValue("script", "fail");
        ran(tab);
        ctrl(tab, 's');
        assertThat(tab.getTableDataAsJson().getString("notice")).isEqualTo(
                "Step 1 fails: make it work before it goes into the route");
        assertThat(tab.getTableDataAsJson().get("pendingWrite")).isNull();
    }

    @Test
    void aMessageOfTheIntegrationIsTriedWithItsHeaders() throws Exception {
        List<Map<String, Object>> seen = new CopyOnWriteArrayList<>();
        TransformTab tab = new TransformTab(ctx, (step, input, headers, variables) -> {
            seen.add(headers);
            JsonObject answer = new JsonObject();
            answer.put("status", "ok");
            answer.put("result", input + " from " + headers.get("CamelFileName"));
            return answer;
        });
        tab.setInputValue("steps", "[{\"script\": \"a\"}, {\"script\": \"b\"}]");
        tab.setInputValue("step", "2");
        ran(tab);
        seen.clear();

        tab.trySample(new TransformRun.Sample(
                "{\"sku\": \"MUG\"}", Map.of("CamelFileName", "orders.json"),
                Map.of("tenant", "acme"), "error orders/toStock"));
        ran(tab);

        assertThat(tab.steps().selectedIndex()).isZero();
        assertThat(tab.focus()).isEqualTo(TransformTab.Pane.SCRIPT);
        assertThat(seen).isNotEmpty().allSatisfy(h -> assertThat(h).containsEntry("CamelFileName", "orders.json"));
        JsonObject data = tab.getTableDataAsJson();
        assertThat(data.getString("sampleFrom")).isEqualTo("error orders/toStock");
        Map<String, Object> headers = data.getMap("headers");
        Map<String, Object> variables = data.getMap("variables");
        assertThat(headers).containsEntry("CamelFileName", "orders.json");
        assertThat(variables).containsEntry("tenant", "acme");
        String screen = TuiTestHelper.renderToString(tab, 120, 36);
        assertThat(screen).contains("sample error orders/toStock (1 header, 1 variable) ›", "Before · message");

        // a sample of a file is a message of its own: no headers
        Path file = dir.resolve("other.json");
        Files.writeString(file, "{}");
        tab.loadSample(file);
        data = tab.getTableDataAsJson();
        assertThat(data.get("headers")).isNull();
        assertThat(data.getString("sampleFile")).isEqualTo("other.json");
    }

    /** A Map or List body is kept as its toString by History and Errors: Transform says so, until it is JSON. */
    @Test
    void aListBodyKeptAsTextIsNoted() {
        TransformTab tab = echoTab();
        tab.trySample(new TransformRun.Sample(
                "[{sku=MUG, qty=2}]", Map.of(), Map.of(), "error orders/toStock",
                "java.util.ArrayList"));
        ran(tab);

        assertThat(TuiTestHelper.renderToString(tab, 120, 36)).contains("note: the body was data in");

        // edited into JSON, the note goes
        tab.setInputValue("step", "1");
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.SHIFT));
        for (int i = 0; i < 20; i++) {
            tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.BACKSPACE));
            tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.DELETE));
        }
        type(tab, "[{\"sku\": \"MUG\"}]");
        assertThat(TuiTestHelper.renderToString(tab, 120, 36)).doesNotContain("note: the body was");

        assertThat(TransformRun.Sample.dataAsText("java.util.LinkedHashMap", "{sku=MUG}")).isNotNull();
        assertThat(TransformRun.Sample.dataAsText("java.lang.String", "{sku=MUG}")).isNull();
        // as Errors keeps the class: its short name
        assertThat(TransformRun.Sample.dataAsText("ArrayList", "[{sku=MUG}]"))
                .startsWith("the body was data in the route (ArrayList)");
        assertThat(TransformRun.Sample.dataAsText(null, "{sku=MUG}")).isNull();
    }

    @Test
    void aSampleSaysWhereItsMessageComesFrom() {
        ErrorInfo error = new ErrorInfo();
        error.routeId = "orders";
        error.nodeId = "toStock";
        error.body = "x";
        assertThat(TransformRun.Sample.of(error).from()).isEqualTo("error orders/toStock");
        assertThat(TransformRun.Sample.of(error).extras()).isEmpty();
        HistoryEntry step = new HistoryEntry();
        step.routeId = "orders";
        assertThat(TransformRun.Sample.of(step).from()).isEqualTo("history orders");
        TraceEntry trace = new TraceEntry();
        trace.nodeId = "log1";
        trace.headers = Map.of("a", 1, "b", 2);
        assertThat(TransformRun.Sample.of(trace).from()).isEqualTo("trace log1");
        assertThat(TransformRun.Sample.of(trace).extras()).isEqualTo("2 headers");
        assertThat(TransformRun.Sample.of(new ErrorInfo()).from()).isEqualTo("error");
        // a body that was data comes as JSON from Camel 4.25 on (CAMEL-28612): that is the sample, not its toString
        ErrorInfo data = new ErrorInfo();
        data.body = "[{sku=MUG}]";
        data.bodyType = "ArrayList";
        data.bodyJson = "[{\"sku\":\"MUG\"}]";
        TransformRun.Sample sample = TransformRun.Sample.of(data);
        assertThat(sample.body()).isEqualTo("[{\"sku\":\"MUG\"}]");
        assertThat(sample.dataAsText()).isNull();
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
        ran(tab);

        String screen = TuiTestHelper.renderToString(tab, 120, 36);

        String[] rows = screen.split("\n");
        assertThat(rows[0]).contains("sample typed › [simple] ✓", "in a local scratch context");
        assertThat(rows[1]).contains("Before · sample", "Step 1 of 1 · simple", "After · ");
        assertThat(screen).contains("hello|${BODY}", "→ String");
    }

    @Test
    void theScriptIsAStripOnTopInASmallTerminal() {
        TransformTab tab = echoTab();

        String screen = TuiTestHelper.renderToString(tab, 80, 24);

        String[] rows = screen.split("\n");
        assertThat(rows[1]).contains("Step 1 of 1 · simple").doesNotContain("Before");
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

        assertThat(text).contains("{\n  \"id\": 7\n}", "→ LinkedHashMap · Map of 1 key: id",
                "note: the body is JSON text", "ran in the running integration (pid 42)");
    }

    @Test
    void theOutputOfADataFormatShowsItsClassAndShape() {
        JsonObject answer = new JsonObject();
        answer.put("status", "ok");
        answer.put("dataFormat", "csv");
        answer.put("output", "[{\"sku\":\"MUG\"}]");
        answer.put("outputClass", "java.util.ArrayList");
        answer.put("outputShape", "a List of 1 element");

        String text = text(TransformRun.afterLines(answer, false));

        assertThat(text).contains("\"sku\": \"MUG\"", "→ ArrayList · a List of 1 element");
        assertThat(TransformRun.outputText(answer)).isEqualTo("[{\"sku\":\"MUG\"}]");
    }

    @Test
    void theOutputOfAMarshalShowsTheShortNameOfItsClass() {
        JsonObject answer = new JsonObject();
        answer.put("status", "ok");
        answer.put("dataFormat", "jacksonXml");
        answer.put("output", "<item/>");
        answer.put("outputClass", "org.apache.camel.converter.stream.InputStreamCache");

        String text = text(TransformRun.afterLines(answer, false));

        assertThat(text).contains("→ InputStreamCache").doesNotContain("org.apache.camel");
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
        assertThat(text(TransformRun.afterLines(null, true))).contains("Write the script of this step");
    }

    @Test
    void aMapOrListGoesToTheNextStepAsJson() {
        JsonObject answer = new JsonObject();
        answer.put("status", "ok");
        answer.put("result", List.of(Map.of("sku", "MUG")));
        assertThat(TransformRun.outputText(answer)).isEqualTo("[{\"sku\":\"MUG\"}]");

        answer.put("result", null);
        assertThat(TransformRun.outputText(answer)).isNull();
    }

    @Test
    void theScriptOfADataFormatIsItsNameAndOptions() {
        TransformRun.DataFormatSpec csv = TransformRun.DataFormatSpec.parse(" csv useMaps=true,delimiter=; ");
        assertThat(csv.name()).isEqualTo("csv");
        assertThat(csv.options()).containsEntry("useMaps", "true").containsEntry("delimiter", ";");

        TransformRun.DataFormatSpec lines = TransformRun.DataFormatSpec.parse("csv\nuseMaps=true\nskipHeaderRecord=true");
        assertThat(lines.options()).containsOnlyKeys("useMaps", "skipHeaderRecord");

        TransformRun.DataFormatSpec json = TransformRun.DataFormatSpec.parse("csv {\"useMaps\": true}");
        assertThat(json.options()).containsEntry("useMaps", true);
        assertThat(TransformRun.DataFormatSpec.parse("csv{\"useMaps\": true}").name()).isEqualTo("csv");

        assertThat(TransformRun.DataFormatSpec.parse("jacksonXml").options()).isEmpty();
        assertThatThrownBy(() -> TransformRun.DataFormatSpec.parse("csv useMaps"))
                .hasMessage("the option useMaps has no value: write it as name=value, as in csv useMaps=true");
        assertThat(new TransformRun.Step("unmarshal", "csv useMaps=true").label()).isEqualTo("unmarshal csv");
        assertThat(new TransformRun.Step("marshal", "").label()).isEqualTo("marshal ?");
    }

    @Test
    void jsonTextIsPrettyPrinted() {
        assertThat(TransformRun.output("[1,2]")).isEqualTo("[\n  1,\n  2\n]");
        assertThat(TransformRun.output("[not json")).isEqualTo("[not json");
        assertThat(TransformRun.output(null)).isEqualTo("null");
    }

    @Test
    void theFooterNamesTheKeys() {
        TransformTab tab = echoTab();
        List<Span> spans = new ArrayList<>();
        tab.renderFooter(spans);
        String footer = spans.stream().map(Span::content).collect(Collectors.joining());
        assertThat(footer).contains("Tab", "pane", "F5", "run", "kind", "Ctrl+N", "add step", "Ctrl+F", "sample file")
                .doesNotContain("remove step", "C-←→");

        ctrl(tab, 'n');
        spans.clear();
        tab.renderFooter(spans);
        footer = spans.stream().map(Span::content).collect(Collectors.joining());
        assertThat(footer).contains("C-←→", "step", "Ctrl+D", "remove step");
    }

    @Test
    void withoutAnIntegrationTheStepsRunInALocalScratchContext() {
        TransformTab tab = new TransformTab(ctx);
        tab.setInputValue("sample", "hello");
        tab.setInputValue("steps", """
                [{"kind": "simple", "script": "${body.toUpperCase()}"}, {"kind": "simple", "script": "${body} !"}]""");

        await().atMost(30, TimeUnit.SECONDS).until(() -> tab.run().answer(1) != null && !tab.run().isRunning());

        JsonObject answer = tab.run().answer(1);
        assertThat(answer.getString("status")).as(answer.toJson()).isEqualTo("ok");
        assertThat(answer.getString("result")).isEqualTo("HELLO !");
        assertThat(answer.getString("evaluatedIn")).startsWith("a local scratch context");
    }

    /** A mapping as a route has it: unmarshal the CSV, transform with groovy, marshal to JSON (downloads csv). */
    @Test
    @EnabledIfSystemProperty(named = "camel.test.download", matches = "true")
    void aCsvIsUnmarshalledTransformedAndMarshalled() {
        TransformTab tab = new TransformTab(ctx);
        tab.setInputValue("sample", "sku,qty\nMUG,2\nCAP,1\n");
        tab.setInputValue("steps", """
                [{"kind": "unmarshal", "script": "csv useMaps=true"},
                 {"kind": "groovy", "script": "body.collect { [item: it.sku, count: it.qty as int] }"},
                 {"kind": "marshal", "script": "json"}]""");

        await().atMost(120, TimeUnit.SECONDS).until(() -> tab.run().answer(2) != null && !tab.run().isRunning());

        for (int i = 0; i < 3; i++) {
            assertThat(tab.run().answer(i).getString("status")).as(tab.run().answer(i).toJson()).isEqualTo("ok");
        }
        assertThat(tab.run().answer(2).getString("output")).contains("\"item\"", "MUG", "\"count\"");
    }
}
