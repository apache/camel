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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import dev.tamboui.buffer.Buffer;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Color;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Span;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import dev.tamboui.tui.event.MouseButton;
import dev.tamboui.tui.event.MouseEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Higher-level rendering tests for {@link ErrorsTab}. Renders the errors table into a virtual terminal buffer and
 * inspects the rendered output.
 */
class ErrorsTabRenderTest {

    private MonitorContext ctx;
    private IntegrationInfo info;

    @BeforeEach
    void setUp() {
        Theme.resetForTesting();
        info = new IntegrationInfo();
        info.pid = "9999";
        info.name = "error-test-app";

        AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(List.of(info));
        AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(List.of());
        ctx = new MonitorContext(data, infraData);
        ctx.selectedPid = "9999";
    }

    @Test
    void renderErrorsShowsTableHeaders() {
        addError("ID-001", "route1", "to1", "IOException", "Connection refused", false);

        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 160, 30);

        assertTrue(rendered.contains("ID"), "Should show ID header");
        assertTrue(rendered.contains("ROUTE"), "Should show ROUTE header");
        assertTrue(rendered.contains("NODE"), "Should show NODE header");
        assertTrue(rendered.contains("HANDLED"), "Should show HANDLED header");
        assertTrue(rendered.contains("EXCEPTION"), "Should show EXCEPTION header");
        assertTrue(rendered.contains("MESSAGE"), "Should show MESSAGE header");
    }

    @Test
    void renderErrorShowsExchangeId() {
        addError("ID-myhost-1234", "route1", "to1", "IOException", "timeout", false);

        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 160, 30);

        assertTrue(rendered.contains("ID-myhost-1234"), "Should render the exchange ID");
    }

    @Test
    void renderErrorShowsShortExceptionName() {
        addError("ID-001", "route1", "to1", "java.io.IOException", "Connection refused", false);

        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 160, 30);

        assertTrue(rendered.contains("IOException"), "Should show short exception type name");
    }

    @Test
    void renderErrorRouteIdInCyan() {
        addError("ID-001", "my-route", "to1", "Exception", "fail", false);
        // a second row (another kind of error): the first is selected, and the selection highlight hides its colors
        addError("ID-002", "my-route", "to2", "Exception", "fail", false);

        ErrorsTab tab = new ErrorsTab(ctx);

        Rect area = new Rect(0, 0, 160, 30);
        Buffer buffer = Buffer.empty(area);
        Frame frame = Frame.forTesting(buffer);
        tab.render(frame, area);

        boolean foundCyan = findCellWithColor(buffer, "m", Theme.accent());
        assertTrue(foundCyan, "Route ID should use CYAN color");
    }

    @Test
    void renderHandledTrueUsesGreenColor() {
        addError("ID-001", "route1", "to1", "Exception", "handled", true);
        addError("ID-002", "route1", "to2", "Exception", "handled", true);

        ErrorsTab tab = new ErrorsTab(ctx);

        Rect area = new Rect(0, 0, 160, 30);
        Buffer buffer = Buffer.empty(area);
        Frame frame = Frame.forTesting(buffer);
        tab.render(frame, area);

        boolean foundGreen = findCellWithColor(buffer, "t", Theme.success().fg().orElse(Color.GREEN));
        assertTrue(foundGreen, "handled=true should be rendered in GREEN");
    }

    @Test
    void renderHandledFalseUsesRedColor() {
        addError("ID-001", "route1", "to1", "Exception", "unhandled", false);
        addError("ID-002", "route1", "to2", "Exception", "unhandled", false);

        ErrorsTab tab = new ErrorsTab(ctx);

        Rect area = new Rect(0, 0, 160, 30);
        Buffer buffer = Buffer.empty(area);
        Frame frame = Frame.forTesting(buffer);
        tab.render(frame, area);

        boolean foundRed = findCellWithColor(buffer, "f", Theme.error().fg().orElse(Color.LIGHT_RED));
        assertTrue(foundRed, "handled=false should be rendered in LIGHT_RED");
    }

    @Test
    void theFirstErrorIsSelectedSoItsDetailShows() {
        addError("ID-001", "route1", "to1", "Exception", "fail", false);
        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 160, 30);
        assertEquals(0, tab.tableState.selected());
        assertTrue(rendered.contains(ErrorsTab.shortExchangeId("ID-001")), rendered);
    }

    @Test
    void theWheelScrollsThePanelUnderTheMouse() {
        for (int i = 1; i <= 3; i++) {
            // another node each, so each is a kind of error, and a row, of its own
            addError("ID-00" + i, "route1", "to" + i, "java.io.IOException", "fail " + i, false);
        }
        StringBuilder trace = new StringBuilder("java.io.IOException: fail 1");
        for (int i = 0; i < 60; i++) {
            trace.append("\n\tat org.example.Frame").append(i).append(".call(Frame.java:").append(i).append(')');
        }
        info.errors.get(0).stackTrace = trace.toString();
        ErrorsTab tab = new ErrorsTab(ctx);
        Rect area = new Rect(0, 0, 160, 40);
        String before = renderToString(tab, 160, 40);
        int detail = row(before, " Detail ");
        assertTrue(detail > 0, before);

        // over the detail: its lines scroll, the error stays selected
        tab.handleMouseEvent(MouseEvent.scrollDown(40, detail + 5), area);
        tab.handleMouseEvent(MouseEvent.scrollDown(40, detail + 5), area);
        String scrolled = renderToString(tab, 160, 40);
        assertEquals(0, tab.tableState.selected());
        assertFalse(scrolled.contains("Exchange: ID-001"), scrolled);

        // over the table: the next error
        tab.handleMouseEvent(MouseEvent.scrollDown(40, 6), area);
        assertEquals(1, tab.tableState.selected());

        // a click on a row selects it, and its detail starts at the top
        String rows = renderToString(tab, 160, 40);
        tab.handleMouseEvent(MouseEvent.press(MouseButton.LEFT, 40, row(rows, ErrorsTab.shortExchangeId("ID-003"))), area);
        assertEquals(2, tab.tableState.selected());
    }

    private static int row(String rendered, String text) {
        String[] lines = rendered.split("\n");
        for (int y = 0; y < lines.length; y++) {
            if (lines[y].contains(text)) {
                return y;
            }
        }
        return -1;
    }

    @Test
    void renderMultipleErrorsAllAppear() {
        addError("ID-AAA", "route-a", "to1", "IOException", "fail1", false);
        addError("ID-BBB", "route-b", "to2", "NullPointerException", "fail2", true);

        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 160, 30);

        assertTrue(rendered.contains(ErrorsTab.shortExchangeId("ID-AAA")), "Should render first error");
        assertTrue(rendered.contains(ErrorsTab.shortExchangeId("ID-BBB")), "Should render second error");
        assertTrue(rendered.contains("IOException"), "Should render first exception type");
        assertTrue(rendered.contains("NullPointerException"), "Should render second exception type");
    }

    @Test
    void renderEmptyErrorsShowsPlaceholder() {
        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 160, 20);

        // in the first column, under ID, as the empty state of the other tabs (it was under MESSAGE)
        String header = rendered.lines().filter(l -> l.contains("EXCEPTION")).findFirst().orElseThrow();
        String empty = rendered.lines().filter(l -> l.contains("No errors")).findFirst().orElseThrow();
        assertEquals(header.indexOf("ID"), empty.indexOf("No errors"), rendered);
    }

    @Test
    void renderShowsTheRepeatCountOfAStorm() {
        addError("ID-001", "route1", "to1", "IOException", "Connection refused", false);
        info.errors.get(0).repeatCount = 188;
        info.errors.get(0).repeatFirstTimestamp = System.currentTimeMillis() - 60000;
        addError("ID-002", "route2", "to2", "IllegalStateException", "boom", false);

        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 160, 30);

        assertTrue(rendered.contains("COUNT"), "Should show COUNT header");
        assertTrue(rendered.contains("188"), "Should show how often this kind of error happened");
    }

    @Test
    void renderShowsErrorCount() {
        addError("ID-001", "r1", "n1", "Ex", "m1", false);
        addError("ID-002", "r2", "n2", "Ex", "m2", false);

        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 160, 30);

        assertTrue(rendered.contains("Errors [2]"), "Title should show error count");
        assertFalse(rendered.contains("happened"), "No more errors happened than are listed");
    }

    @Test
    void theCountIsOnTheNewestEntryOfAKindAndTheTitleSaysHowManyHappened() {
        // the registry keeps the newest 3 of each kind: 3 of 3 connection failures, and the 8th to 10th rejection
        for (int i = 1; i <= 3; i++) {
            addError("ID-00" + i, "supplier", "throwException1", "ConnectException", "supplier unreachable", true);
            info.errors.get(info.errors.size() - 1).repeatCount = i;
        }
        for (int i = 8; i <= 10; i++) {
            addError("ID-01" + i, "stock-check", "setBody1", "CallNotPermittedException", "OPEN", true);
            info.errors.get(info.errors.size() - 1).repeatCount = i;
        }
        info.errorCount = 13;

        assertEquals(Set.copyOf(List.of(info.errors.get(2), info.errors.get(5))),
                Set.copyOf(ErrorsTab.newestOfEachKind(info.errors)));

        String rendered = renderToString(new ErrorsTab(ctx), 160, 30);
        assertTrue(rendered.contains("Errors [2] 13 happened, a row per kind"), rendered);
        assertFalse(rendered.contains("ID-018"), "a row per kind: the older entries are not listed");
        assertTrue(rendered.contains("10"));
    }

    @Test
    void aKindOfErrorIsOneRowAndTheDetailStepsThroughItsKeptExchanges() {
        // the chaos storm of the timer-log example: the registry keeps the newest 3 of 23
        for (int i = 21; i <= 23; i++) {
            addError("ID-0" + i, "timer-log", "setBody1", "ChaosException", "Chaos error of rule r1", false);
            ErrorInfo ei = info.errors.get(info.errors.size() - 1);
            ei.repeatCount = i;
            ei.timestamp = System.currentTimeMillis() - (23 - i) * 1000L;
        }
        info.errorCount = 23;
        ErrorsTab tab = new ErrorsTab(ctx);
        tab.onTabSelected();

        String rendered = renderToString(tab, 160, 30);
        assertTrue(rendered.contains("Errors [1] 23 happened, a row per kind"), rendered);
        assertTrue(rendered.contains("ID-023"), rendered);
        assertFalse(rendered.contains("ID-021"), "the older exchanges of the kind have no row of their own");
        assertTrue(rendered.contains("Repeated: 23 times"), rendered);
        assertTrue(rendered.contains("exchange 3 of 3 (the newest)"), rendered);

        // [ goes to the older exchanges; the count stays the count of the kind
        tab.handleKeyEvent(KeyEvent.ofChar('[', KeyModifiers.NONE));
        rendered = renderToString(tab, 160, 30);
        assertTrue(rendered.contains("exchange 2 of 3"), rendered);
        assertTrue(rendered.contains("Exchange: ID-022"), rendered);
        assertTrue(rendered.contains("Repeated: 23 times"), rendered);

        tab.handleKeyEvent(KeyEvent.ofChar('[', KeyModifiers.NONE));
        tab.handleKeyEvent(KeyEvent.ofChar('[', KeyModifiers.NONE));
        rendered = renderToString(tab, 160, 30);
        assertTrue(rendered.contains("exchange 1 of 3 (the oldest)"), "stops at the oldest: " + rendered);

        tab.handleKeyEvent(KeyEvent.ofChar(']', KeyModifiers.NONE));
        rendered = renderToString(tab, 160, 30);
        assertTrue(rendered.contains("exchange 2 of 3"), rendered);

        List<Span> footer = new ArrayList<>();
        tab.renderFooter(footer);
        assertTrue(footer.stream().anyMatch(sp -> sp.content().contains("older/newer")));
    }

    @Test
    void renderNoSelectionShowsPrompt() {
        ctx.selectedPid = null;

        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 120, 15);

        assertTrue(rendered.contains("No integration selected") || rendered.contains("Select an integration"),
                "Should show selection prompt when no integration selected");
    }

    @Test
    void renderShowsSortColumn() {
        addError("ID-001", "r1", "n1", "Ex", "msg", false);

        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 160, 30);

        assertTrue(rendered.contains("ID▼"), "Column header should show sort indicator on default sort column");
    }

    @Test
    void sortCycleChangesSortIndicator() {
        addError("ID-001", "r1", "n1", "Ex", "msg", false);

        ErrorsTab tab = new ErrorsTab(ctx);

        // Press 's' to cycle sort
        tab.handleKeyEvent(KeyEvent.ofChar('s', KeyModifiers.NONE));

        String rendered = renderToString(tab, 160, 30);
        assertTrue(rendered.contains("AGO▼"), "Sort should cycle to 'age'");
    }

    @Test
    void handledFilterCycleFiltersErrors() {
        addError("ID-001", "r1", "n1", "Ex", "unhandled", false);
        addError("ID-002", "r2", "n2", "Ex", "handled", true);

        ErrorsTab tab = new ErrorsTab(ctx);

        // Default shows all
        String all = renderToString(tab, 160, 30);
        assertTrue(all.contains(ErrorsTab.shortExchangeId("ID-001")), "All filter should show unhandled errors");
        assertTrue(all.contains(ErrorsTab.shortExchangeId("ID-002")), "All filter should show handled errors");

        // Press 'f' to filter to handled=true
        tab.handleKeyEvent(KeyEvent.ofChar('f', KeyModifiers.NONE));
        String handledOnly = renderToString(tab, 160, 30);
        assertTrue(handledOnly.contains(ErrorsTab.shortExchangeId("ID-002")), "handled filter should show handled error");
        assertFalse(handledOnly.contains(ErrorsTab.shortExchangeId("ID-001")), "handled filter should hide unhandled error");
    }

    @Test
    void renderFooterHintsContainExpectedKeys() {
        ErrorsTab tab = new ErrorsTab(ctx);
        List<Span> footerSpans = new ArrayList<>();
        tab.renderFooter(footerSpans);

        String footer = footerSpans.stream()
                .map(Span::content)
                .reduce("", String::concat);

        assertTrue(footer.contains("Esc"), "Footer should contain Esc hint");
        assertTrue(footer.contains("sort"), "Footer should contain sort hint");
        // the handled filter and wrap are view settings: in the view bar, with the Errors and Diagram views
        SubViewBar.Spec bar = tab.subViewBar();
        assertTrue(bar.toggles().stream().anyMatch(t -> t.key().equals("f") && t.label().equals("handled")),
                "View bar should contain the handled filter");
        assertTrue(bar.toggles().stream().anyMatch(t -> t.key().equals("w")), "View bar should contain wrap");
    }

    @Test
    void renderErrorMessageContent() {
        addError("ID-001", "route1", "to1", "Exception", "Connection refused to host:8080", false);

        ErrorsTab tab = new ErrorsTab(ctx);
        String rendered = renderToString(tab, 160, 30);

        assertTrue(rendered.contains("Connection refused"), "Should render the error message");
    }

    // ---- Helper methods ----

    /** t opens Transform with the message that failed, its headers and variables (CAMEL-28610). */
    @Test
    void tTriesTheMessageThatFailedInTransform() {
        addError("ID-001", "orders", "toStock", "java.io.IOException", "timeout", false);
        ErrorInfo ei = info.errors.get(0);
        ei.body = "{\"sku\": \"MUG\"}";
        ei.headers.put("CamelFileName", "orders.json");
        List<TransformRun.Sample> tried = new ArrayList<>();
        ctx.tryInTransform = tried::add;
        ErrorsTab tab = new ErrorsTab(ctx);
        tab.onTabSelected();
        renderToString(tab, 160, 30);
        assertTrue(footer(tab).contains("try in Transform"), footer(tab));

        assertTrue(tab.handleKeyEvent(KeyEvent.ofChar('t', KeyModifiers.NONE)));

        assertEquals(1, tried.size());
        assertEquals("{\"sku\": \"MUG\"}", tried.get(0).body());
        assertEquals("orders.json", tried.get(0).headers().get("CamelFileName"));
        assertEquals("error orders/toStock", tried.get(0).from());
    }

    private static String footer(ErrorsTab tab) {
        List<Span> spans = new ArrayList<>();
        tab.renderFooter(spans);
        return spans.stream().map(Span::content).reduce("", String::concat);
    }

    private void addError(
            String exchangeId, String routeId, String nodeId,
            String exceptionType, String message, boolean handled) {
        ErrorInfo ei = new ErrorInfo();
        ei.exchangeId = exchangeId;
        ei.routeId = routeId;
        ei.nodeId = nodeId;
        ei.exceptionType = exceptionType;
        ei.exceptionMessage = message;
        ei.handled = handled;
        ei.timestamp = System.currentTimeMillis();
        info.errors.add(ei);
    }

    private static String renderToString(MonitorTab tab, int width, int height) {
        Rect area = new Rect(0, 0, width, height);
        Buffer buffer = Buffer.empty(area);
        Frame frame = Frame.forTesting(buffer);
        tab.render(frame, area);
        return HealthTabRenderTest.bufferToString(buffer);
    }

    private static boolean findCellWithColor(Buffer buffer, String symbol, Color expectedFg) {
        for (int y = 0; y < buffer.height(); y++) {
            for (int x = 0; x < buffer.width(); x++) {
                var cell = buffer.get(x, y);
                if (symbol.equals(cell.symbol())) {
                    var fg = cell.style().fg().orElse(null);
                    if (expectedFg.equals(fg)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
