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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import dev.tamboui.text.Span;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Replay screen ({@link ReplayTab}) with the report of a replay.
 */
class ReplayTabRenderTest {

    private final List<Runnable> tasks = new ArrayList<>();
    private List<Result> results = List.of(
            MessageReplaysTest.same("001"), MessageReplaysTest.changed("002"), MessageReplaysTest.newCall("003"));
    private final MessageReplays replays = new MessageReplays((request, each) -> results.forEach(each::test), tasks::add);
    private MonitorContext ctx;
    private ReplayTab tab;

    @BeforeEach
    void setUp() {
        Theme.resetForTesting();
        ctx = new MonitorContext(new AtomicReference<>(List.of()), new AtomicReference<>(List.of()));
        tab = new ReplayTab(ctx, replays);
    }

    private void replay() {
        replays.run(MessageReplaysTest.request(), results.size());
        tasks.remove(0).run();
    }

    private String screen() {
        return TuiTestHelper.renderToString(tab, 140, 30);
    }

    private String footer() {
        List<Span> spans = new ArrayList<>();
        tab.renderFooter(spans);
        return spans.stream().map(Span::content).reduce("", String::concat);
    }

    @Test
    void theFirstMessageThatIsDifferentIsShown() {
        replay();

        assertThat(screen())
                .contains("Replay to orders of shop [1/3 same]")
                .contains("001").contains("002").contains("003")
                .contains("Message 002")
                .contains("✘ http://…/shipping ━▶ ✔ answer")
                .contains("▸ sent to http://localhost:8080/shipping: body /items/0/id")
                .contains("recorded  1").contains("now       2")
                .contains("sent to http://localhost:8080/shipping: header region")
                .doesNotContain("httpMethod");
        assertThat(footer()).contains("ignore /items/*/id").contains("replay again");
    }

    @Test
    void callsThatAreNewOrGone() {
        replay();
        screen();
        tab.navigateDown();

        assertThat(screen())
                .contains("Message 003")
                .contains("- file:audit ━▶ + http://…/charge ━▶ ✔ answer")
                .contains("now calls http://localhost:8080/charge, which was not recorded")
                .contains("no longer calls file:audit");
        assertThat(footer()).doesNotContain("ignore");
    }

    @Test
    void theSelectedValueIsIgnored() {
        replay();
        screen();
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.NONE));
        assertThat(tab.isDetailFocused()).isTrue();
        tab.navigateDown();
        assertThat(screen()).contains("▸ sent to http://localhost:8080/shipping: header region");

        tab.handleKeyEvent(KeyEvent.ofChar('i', KeyModifiers.NONE));
        assertThat(screen()).contains("Ignored: header:region")
                .contains("▸ sent to http://localhost:8080/shipping: body /items/0/id")
                .doesNotContain("recorded  EU");

        tab.handleKeyEvent(KeyEvent.ofChar('i', KeyModifiers.NONE));
        // the message stays selected, now that it is the same
        assertThat(screen()).contains("Message 002").contains("[2/3 same]")
                .contains("The answer, and what the route sends, are as recorded");
    }

    @Test
    void asksTheAiAboutAMessageThatIsDifferent() {
        List<String> questions = new ArrayList<>();
        List<String> notifications = new ArrayList<>();
        ctx.notificationCallback = (message, error) -> notifications.add(message);
        ctx.askAiCallback = new MonitorContext.AskAi() {
            @Override
            public void fixProblem(Path file, int line, String problem, String lineText) {
            }

            @Override
            public void ask(String question) {
                questions.add(question);
            }
        };
        KeyEvent ask = KeyEvent.ofKey(KeyCode.F8, KeyModifiers.SHIFT);
        // nothing was replayed
        tab.handleKeyEvent(ask);
        assertThat(questions).isEmpty();

        replay();
        screen();
        List<Span> hints = new ArrayList<>();
        tab.renderFKeyHints(hints);
        assertThat(hints).extracting(Span::content).anyMatch(c -> c.contains("explain with AI"));
        tab.handleKeyEvent(ask);
        assertThat(questions).singleElement().asString().contains("Message 002").contains("folder recordings/orders");

        tab.navigateUp();
        screen();
        tab.handleKeyEvent(ask);
        assertThat(questions).hasSize(1);
        assertThat(notifications).anyMatch(n -> n.contains("Message 001 is not different"));
    }

    @Test
    void theReportFillsInWhileItRunsAndTellsWhatWasBefore() {
        replays.run(MessageReplaysTest.request(), 3);
        assertThat(screen()).contains("[3 to go]").contains("Replaying");
        assertThat(footer()).contains("stop").doesNotContain("replay again");
        tasks.remove(0).run();
        screen();

        results = List.of(
                MessageReplaysTest.same("001"), MessageReplaysTest.same("002"), MessageReplaysTest.same("003"));
        tab.handleKeyEvent(KeyEvent.ofChar('r', KeyModifiers.NONE));
        tasks.remove(0).run();
        assertThat(screen()).contains("[3/3 same, 1 same before]");
    }

    @Test
    void changesTheReplayInTheForm() {
        List<MessageReplays.Request> opened = new ArrayList<>();
        ctx.changeReplay = opened::add;
        replay();
        tab.handleKeyEvent(KeyEvent.ofChar('e', KeyModifiers.NONE));

        assertThat(opened).containsExactly(replays.current().request());
    }

    @Test
    void theReportAsJson() {
        assertThat(tab.getTableDataAsJson()).isNull();
        replay();
        screen();

        JsonObject json = tab.getTableDataAsJson();
        assertThat(json).containsEntry("tab", "Replay").containsEntry("route", "orders").containsEntry("running", false)
                .containsEntry("same", 1L).containsEntry("different", 2L).containsEntry("selectedIndex", 1);
        assertThat((JsonArray) json.get("rows")).hasSize(3);
        assertThat(json).doesNotContainKey("results");
    }

    @Test
    void theHelpIsThere() {
        assertThat(tab.getHelpText()).contains("Replay");
    }
}
