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

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import dev.tamboui.buffer.Buffer;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Color;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Span;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import dev.tamboui.tui.event.MouseButton;
import dev.tamboui.tui.event.MouseEvent;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Higher-level rendering tests for {@link OverviewTab}. These tests render the tab into a virtual terminal buffer via
 * {@link Frame#forTesting(Buffer)} and inspect the rendered cell content.
 */
class OverviewTabRenderTest {

    private MonitorContext ctx;
    private IntegrationInfo info;

    @BeforeEach
    void setUp() {
        Theme.resetForTesting();

        info = new IntegrationInfo();
        info.pid = "1234";
        info.name = "test-app";

        AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(List.of(info));
        AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(List.of());
        ctx = new MonitorContext(data, infraData);
        ctx.selectedPid = "1234";
    }

    @AfterEach
    void tearDown() {
        Theme.resetForTesting();
    }

    @Test
    void renderShowsTableHeaders() {
        info.state = 5;

        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();
        String rendered = TuiTestHelper.renderToString(tab, 160, 30);

        assertTrue(rendered.contains("PID"), "Should show PID header");
        assertTrue(rendered.contains("NAME"), "Should show NAME header");
        assertTrue(rendered.contains("STATUS"), "Should show STATUS header");
        assertTrue(rendered.contains("TOTAL"), "Should show TOTAL header");
    }

    @Test
    void noTimesBeforeTheFirstExchange() {
        // quick-start/rest-api before its first request: the percentiles are there, all 0
        info.state = 5;
        info.p50Time = 0;
        info.p95Time = 0;
        info.p99Time = 0;

        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();
        String row = TuiTestHelper.renderToString(tab, 160, 30).lines().filter(l -> l.contains("test-app")).findFirst()
                .orElseThrow();
        assertFalse(row.contains("0ms/0ms/0ms"), row);

        info.exchangesTotal = 1;
        row = TuiTestHelper.renderToString(tab, 160, 30).lines().filter(l -> l.contains("test-app")).findFirst()
                .orElseThrow();
        assertTrue(row.contains("0ms/0ms/0ms"), row);
    }

    @Test
    void theNumbersStandNextToTheNamesOnAWideScreen() {
        info.state = 5;
        info.name = "circuit-breaker";

        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();
        String header = TuiTestHelper.renderToString(tab, 200, 30).lines()
                .filter(l -> l.contains("VERSION")).findFirst().orElseThrow();

        // NAME is as wide as the names need, not the rest of a 200 wide screen
        int name = header.indexOf("NAME");
        assertTrue(header.indexOf("VERSION") - name < 30, header);
    }

    @Test
    void tableDataExportsUptimeAsDurationNotStartTimestamp() {
        info.state = 5;
        info.uptime = System.currentTimeMillis() - 2 * 60 * 1000;
        info.ago = "2m0s";

        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();
        JsonObject data = tab.getTableDataAsJson();
        JsonObject row = (JsonObject) ((JsonArray) data.get("rows")).get(0);

        assertEquals("2m0s", row.get("uptime"), "uptime must be the elapsed duration shown on screen");
        long millis = ((Number) row.get("uptimeMillis")).longValue();
        assertTrue(millis >= 2 * 60 * 1000 && millis < 3 * 60 * 1000, "uptimeMillis was " + millis);
        assertEquals(Instant.ofEpochMilli(info.uptime).toString(), row.get("startedAt"));
    }

    @Test
    void renderShowsIntegrationData() {
        info.state = 5;

        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();
        String rendered = TuiTestHelper.renderToString(tab, 160, 30);

        assertTrue(rendered.contains("1234"), "Should render PID");
        assertTrue(rendered.contains("test-app"), "Should render integration name");
    }

    @Test
    void renderNameInCyan() {
        info.state = 5;

        // Ensure no row is selected (highlighted), otherwise the highlight style
        // overrides fg colors to WHITE.
        ctx.selectedPid = null;
        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();

        Rect area = new Rect(0, 0, 160, 30);
        Buffer buffer = Buffer.empty(area);
        Frame frame = Frame.forTesting(buffer);
        tab.render(frame, area);

        Color infoFg = Theme.info().fg().orElse(Color.CYAN);
        boolean foundCyan = TuiTestHelper.findCellWithColor(buffer, "t", infoFg);
        assertTrue(foundCyan, "Name should be rendered in Theme.info() color");
    }

    @Test
    void renderStartedStatusInGreen() {
        info.state = 5;

        // Ensure no row is selected (highlighted), otherwise the highlight style
        // overrides fg colors to WHITE.
        ctx.selectedPid = null;
        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();

        Rect area = new Rect(0, 0, 160, 30);
        Buffer buffer = Buffer.empty(area);
        Frame frame = Frame.forTesting(buffer);
        tab.render(frame, area);

        Color successFg = Theme.success().fg().orElse(Color.LIGHT_GREEN);
        boolean foundGreen = TuiTestHelper.findCellWithColor(buffer, "R", successFg);
        assertTrue(foundGreen, "Running status should be rendered in Theme.success() color");
    }

    @Test
    void renderStoppedStatusInRed() {
        info.state = 9;

        // Ensure no row is selected (highlighted), otherwise the highlight style
        // overrides fg colors to WHITE.
        ctx.selectedPid = null;
        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();

        Rect area = new Rect(0, 0, 160, 30);
        Buffer buffer = Buffer.empty(area);
        Frame frame = Frame.forTesting(buffer);
        tab.render(frame, area);

        Color errorFg = Theme.error().fg().orElse(Color.LIGHT_RED);
        boolean foundRed = TuiTestHelper.findCellWithColor(buffer, "S", errorFg);
        assertTrue(foundRed, "Stopped status should be rendered in Theme.error() color");
    }

    @Test
    void renderMultipleIntegrationsAllAppear() {
        IntegrationInfo info2 = new IntegrationInfo();
        info2.pid = "5678";
        info2.name = "other-app";
        info2.state = 5;

        AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(List.of(info, info2));
        AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(List.of());
        MonitorContext ctx2 = new MonitorContext(data, infraData);

        OverviewTab tab = new OverviewTab(ctx2, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();
        String rendered = TuiTestHelper.renderToString(tab, 160, 30);

        assertTrue(rendered.contains("test-app"), "Should render first integration");
        assertTrue(rendered.contains("other-app"), "Should render second integration");
    }

    @Test
    void renderShowsSortColumn() {
        info.state = 5;

        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();
        String rendered = TuiTestHelper.renderToString(tab, 160, 30);

        assertTrue(rendered.contains("NAME▼") || rendered.contains("NAME▲"),
                "Default sort should show indicator on NAME column");
    }

    @Test
    void sortCycleChangesSortIndicator() {
        info.state = 5;

        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();

        tab.handleKeyEvent(KeyEvent.ofChar('s', KeyModifiers.NONE));
        String rendered = TuiTestHelper.renderToString(tab, 160, 30);
        assertTrue(rendered.contains("VERSION▼") || rendered.contains("VERSION▲"),
                "After one sort cycle, indicator should move to VERSION");
    }

    @Test
    void renderFooterHints() {
        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();
        List<Span> footerSpans = new ArrayList<>();
        tab.renderFooter(footerSpans);

        String footer = footerSpans.stream()
                .map(Span::content)
                .reduce("", String::concat);

        assertTrue(footer.contains("sort"), "Footer should contain sort hint");
    }

    @Test
    void theFooterOfAnOpenedProjectHasNoKeysOfARunningOne() {
        info.phantom = true;
        ctx.selectedPid = info.pid;
        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        });
        List<Span> spans = new ArrayList<>();
        tab.renderFooter(spans);

        String footer = spans.stream().map(Span::content).reduce("", String::concat);
        assertTrue(tab.showsAbout(), "one integration shows as About");
        assertTrue(footer.contains("integrations"), footer);
        assertFalse(footer.contains("timeline") || footer.contains("diagram"), footer);
    }

    @Test
    void renderFailedCountInRed() {
        info.state = 5;
        info.failed = 42;

        // Ensure no row is selected (highlighted), otherwise the highlight style
        // overrides fg colors to WHITE.
        ctx.selectedPid = null;
        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();

        Rect area = new Rect(0, 0, 160, 30);
        Buffer buffer = Buffer.empty(area);
        Frame frame = Frame.forTesting(buffer);
        tab.render(frame, area);

        Color errorFg = Theme.error().fg().orElse(Color.LIGHT_RED);
        boolean foundRed = TuiTestHelper.findCellWithColor(buffer, "4", errorFg);
        assertTrue(foundRed, "Failed count should be rendered in Theme.error() color");
    }

    @Test
    void clickingAnIntegrationRowSelectsItAndFiresPidChange() {
        info.state = 5;
        IntegrationInfo info2 = new IntegrationInfo();
        info2.pid = "5678";
        info2.name = "other-app";
        info2.state = 5;

        AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(List.of(info, info2));
        AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(List.of());
        MonitorContext ctx2 = new MonitorContext(data, infraData);
        // The default sort is by name, so the rows are ordered other-app (5678), test-app (1234).
        // Start with test-app selected so that clicking the first row (other-app) changes the selection.
        ctx2.selectedPid = "1234";

        boolean[] pidChanged = { false };
        OverviewTab tab
                = new OverviewTab(ctx2, new MetricsCollector(), new HashSet<>(), () -> pidChanged[0] = true).showIntegrations();

        Rect area = new Rect(0, 0, 160, 30);
        renderOnce(tab, area);

        // The border and header put the first data row at tableArea.y() + 2.
        Rect tableArea = tab.getTableArea();
        int firstRowY = tableArea.y() + 2;
        assertTrue(tab.handleMouseEvent(MouseEvent.press(MouseButton.LEFT, tableArea.x() + 2, firstRowY), area),
                "a click on an integration row is consumed");
        assertEquals("5678", ctx2.selectedPid, "clicking the first row (other-app) selects that integration");
        assertTrue(pidChanged[0], "selecting a different integration fires the pid-changed callback");
    }

    @Test
    void infraServicesRenderInSeparatePanel() {
        info.state = 5;
        InfraInfo infra = new InfraInfo();
        infra.pid = "9999";
        infra.alias = "kafka";
        infra.alive = true;

        AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(List.of(info));
        AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(List.of(infra));
        MonitorContext ctx2 = new MonitorContext(data, infraData);
        ctx2.selectedPid = "1234";

        OverviewTab tab = new OverviewTab(ctx2, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();
        String rendered = TuiTestHelper.renderToString(tab, 160, 30);

        assertTrue(rendered.contains("Dev/Infra Services"), "Should show infra panel title");
        assertTrue(rendered.contains("kafka"), "Should show infra service alias");
        assertTrue(rendered.contains("SERVICE"), "Infra panel should have SERVICE header");
    }

    @Test
    void theIntegrationsKeepTheirRowsWhenTheInfraAndChartPanelsDoNotFit() {
        List<IntegrationInfo> infos = new ArrayList<>();
        for (String name : List.of("orders", "billing", "shipping")) {
            IntegrationInfo i = new IntegrationInfo();
            i.pid = String.valueOf(1000 + infos.size());
            i.name = name;
            i.state = 5;
            infos.add(i);
        }
        InfraInfo infra = new InfraInfo();
        infra.pid = "9999";
        infra.alias = "kafka";
        infra.alive = true;
        MonitorContext ctx2 = new MonitorContext(new AtomicReference<>(infos), new AtomicReference<>(List.of(infra)));
        ctx2.selectedPid = "1000";
        MetricsCollector metrics = new MetricsCollector();
        metrics.getThroughputHistory().put("1000", new LinkedList<>(List.of(1L, 2L, 3L)));

        OverviewTab tab = new OverviewTab(ctx2, metrics, new HashSet<>(), () -> {
        }).showIntegrations();
        // a short content area: what is left of a 34-row terminal with the log pinned
        String rendered = TuiTestHelper.renderToString(tab, 150, 22);

        assertTrue(rendered.contains("orders"), rendered);
        assertTrue(rendered.contains("billing"), rendered);
        assertTrue(rendered.contains("shipping"), rendered);
        assertTrue(rendered.contains("kafka"), rendered);
    }

    @Test
    void toggleInfraFocusWithKeyI() {
        info.state = 5;
        InfraInfo infra = new InfraInfo();
        infra.pid = "9999";
        infra.alias = "kafka";
        infra.alive = true;

        AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(List.of(info));
        AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(List.of(infra));
        MonitorContext ctx2 = new MonitorContext(data, infraData);
        ctx2.selectedPid = "1234";

        boolean[] pidChanged = { false };
        OverviewTab tab
                = new OverviewTab(ctx2, new MetricsCollector(), new HashSet<>(), () -> pidChanged[0] = true).showIntegrations();

        Rect area = new Rect(0, 0, 160, 30);
        renderOnce(tab, area);

        assertFalse(tab.infraFocused, "infra panel should not be focused initially");

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.NONE));
        assertTrue(tab.infraFocused, "pressing Tab should toggle focus to infra panel");

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.NONE));
        assertFalse(tab.infraFocused, "pressing Tab again should toggle back to integrations");
    }

    @Test
    void toggleInfraIgnoredWhenNoInfra() {
        info.state = 5;

        OverviewTab tab = new OverviewTab(ctx, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();

        assertFalse(tab.infraFocused);
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.NONE));
        assertFalse(tab.infraFocused, "pressing Tab with no infra services should have no effect");
    }

    @Test
    void sortCyclesInfraColumnsWhenInfraFocused() {
        info.state = 5;
        InfraInfo infra = new InfraInfo();
        infra.pid = "9999";
        infra.alias = "kafka";
        infra.alive = true;

        AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(List.of(info));
        AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(List.of(infra));
        MonitorContext ctx2 = new MonitorContext(data, infraData);
        ctx2.selectedPid = "1234";

        OverviewTab tab = new OverviewTab(ctx2, new MetricsCollector(), new HashSet<>(), () -> {
        }).showIntegrations();

        Rect area = new Rect(0, 0, 160, 30);
        renderOnce(tab, area);

        // Toggle to infra panel
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.NONE));
        assertTrue(tab.infraFocused);

        // Default infra sort is SERVICE - pressing 's' should cycle to VERSION
        tab.handleKeyEvent(KeyEvent.ofChar('s', KeyModifiers.NONE));
        String rendered = TuiTestHelper.renderToString(tab, 160, 30);
        assertTrue(rendered.contains("VERSION▼") || rendered.contains("VERSION▲"),
                "After sort cycle in infra panel, indicator should move to VERSION");

        // Integration sort should remain unchanged on NAME
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.NONE));
        assertFalse(tab.infraFocused);
        rendered = TuiTestHelper.renderToString(tab, 160, 30);
        assertTrue(rendered.contains("NAME▼") || rendered.contains("NAME▲"),
                "Integration sort should still be on NAME after infra sort cycle");
    }

    // ---- Helper methods ----

    private void renderOnce(OverviewTab tab, Rect area) {
        Buffer buffer = Buffer.empty(area);
        Frame frame = Frame.forTesting(buffer);
        tab.render(frame, area);
    }

}
