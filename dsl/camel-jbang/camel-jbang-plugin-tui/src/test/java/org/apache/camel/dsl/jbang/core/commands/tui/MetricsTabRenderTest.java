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
import java.util.concurrent.atomic.AtomicReference;

import dev.tamboui.buffer.Buffer;
import dev.tamboui.layout.Rect;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Span;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Higher-level rendering tests for {@link MetricsTab}. Renders the metrics tab into a virtual terminal buffer and
 * inspects the rendered output.
 */
class MetricsTabRenderTest {

    private static final double MB = 1024 * 1024;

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

    @Test
    void renderNoSelectionShowsPrompt() {
        ctx.selectedPid = null;

        MetricsTab tab = new MetricsTab(ctx);
        String rendered = TuiTestHelper.renderToString(tab, 100, 10);

        assertTrue(rendered.contains("No integration selected") || rendered.contains("Select an integration"),
                "Should show selection prompt when no integration selected");
    }

    @Test
    void renderEmptyShowsPlaceholder() {
        MetricsTab tab = new MetricsTab(ctx);
        String rendered = TuiTestHelper.renderToString(tab, 140, 10);

        assertTrue(rendered.contains("No metrics") || rendered.contains("--observe"),
                "Should show placeholder when no metrics exist");
    }

    @Test
    void renderShowsMetricData() {
        addMeter("counter", "camel.exchanges.total", 42L);

        MetricsTab tab = new MetricsTab(ctx);
        // Switch to table mode to see individual metrics
        tab.handleKeyEvent(KeyEvent.ofChar('d', KeyModifiers.NONE));
        String rendered = TuiTestHelper.renderToString(tab, 140, 20);

        assertTrue(rendered.contains("camel.exchanges.total"),
                "Should render the metric name");
    }

    @Test
    void renderShowsTableHeaders() {
        addMeter("counter", "camel.exchanges.total", 10L);

        MetricsTab tab = new MetricsTab(ctx);
        // Switch to table mode
        tab.handleKeyEvent(KeyEvent.ofChar('d', KeyModifiers.NONE));
        String rendered = TuiTestHelper.renderToString(tab, 140, 20);

        assertTrue(rendered.contains("TYPE"), "Should show TYPE header");
        assertTrue(rendered.contains("NAME"), "Should show NAME header");
    }

    @Test
    void renderMetricNameInCyan() {
        // Add two metrics: the first will be auto-selected (highlighted with WHITE fg),
        // but the second row retains its original CYAN color for the metric name.
        addMeter("counter", "some.other.metric", 1L);
        addMeter("counter", "camel.exchanges.total", 5L);

        MetricsTab tab = new MetricsTab(ctx);
        // Switch to table mode
        tab.handleKeyEvent(KeyEvent.ofChar('d', KeyModifiers.NONE));

        Rect area = new Rect(0, 0, 140, 20);
        Buffer buffer = Buffer.empty(area);
        Frame frame = Frame.forTesting(buffer);
        tab.render(frame, area);

        // Use "." which only appears in the metric name (e.g., "camel.exchanges.total"),
        // not in the type label "counter".
        boolean foundCyan = TuiTestHelper.findCellWithColor(buffer, ".", Theme.accent());
        assertTrue(foundCyan, "Metric name should use CYAN color");
    }

    @Test
    void renderMultipleMetricsAllAppear() {
        addMeter("counter", "camel.exchanges.total", 100L);
        addMeter("gauge", "jvm.memory.used", 50L);

        MetricsTab tab = new MetricsTab(ctx);
        // Switch to table mode
        tab.handleKeyEvent(KeyEvent.ofChar('d', KeyModifiers.NONE));
        String rendered = TuiTestHelper.renderToString(tab, 140, 20);

        assertTrue(rendered.contains("camel.exchanges.total"), "Should render first metric name");
        assertTrue(rendered.contains("jvm.memory.used"), "Should render second metric name");
    }

    @Test
    void renderFooterHints() {
        MetricsTab tab = new MetricsTab(ctx);
        List<Span> footerSpans = new ArrayList<>();
        tab.renderFooter(footerSpans);

        String footer = footerSpans.stream()
                .map(Span::content)
                .reduce("", String::concat);

        assertTrue(footer.contains("Esc"), "Footer should contain Esc hint");
        // dashboard and table are views of the view bar, d moves between them
        SubViewBar.Spec bar = tab.subViewBar();
        assertTrue(bar != null && "d".equals(bar.cycleKey()), "View bar should be moved through with d");
        assertTrue(bar.views().stream().anyMatch(v -> v.label().equals("Table")), "View bar should list Table");
    }

    @Test
    void renderShowsMetricType() {
        addMeter("counter", "camel.exchanges.total", 10L);

        MetricsTab tab = new MetricsTab(ctx);
        // Switch to table mode
        tab.handleKeyEvent(KeyEvent.ofChar('d', KeyModifiers.NONE));
        String rendered = TuiTestHelper.renderToString(tab, 140, 20);

        assertTrue(rendered.contains("counter"), "Should render the metric type 'counter'");
    }

    @Test
    void dashboardShowsTheJvmMetersOfMicrometer() {
        addMicrometerJvmMeters();

        assertJvmPanel(TuiTestHelper.renderToString(new MetricsTab(ctx), 140, 30));
    }

    @Test
    void dashboardShowsTheJvmMetersOfOpenTelemetry() {
        addOpenTelemetryJvmMeters();

        assertJvmPanel(TuiTestHelper.renderToString(new MetricsTab(ctx), 140, 30));
    }

    @Test
    void dashboardCountsTheJvmMetersOnceWithBothSets() {
        addMicrometerJvmMeters();
        addOpenTelemetryJvmMeters();

        assertJvmPanel(TuiTestHelper.renderToString(new MetricsTab(ctx), 140, 30));
    }

    @Test
    void dashboardAddsUpTheMemoryPools() {
        // G1: a gauge for each memory pool, and only the old generation has a limit
        for (String pool : new String[] { "G1 Eden Space", "G1 Survivor Space", "G1 Old Gen" }) {
            addGauge("jvm.memory.used", 30 * MB, "area", "heap", "id", pool);
            addGauge("jvm.memory.committed", 60 * MB, "area", "heap", "id", pool);
            addGauge("jvm.memory.max", "G1 Old Gen".equals(pool) ? 400 * MB : -1, "area", "heap", "id", pool);
        }
        addGauge("jvm.memory.used", 40 * MB, "area", "nonheap", "id", "Metaspace");
        addGauge("jvm.memory.used", 5 * MB, "area", "nonheap", "id", "Compressed Class Space");

        assertThat(TuiTestHelper.renderToString(new MetricsTab(ctx), 140, 30))
                .contains("Heap:       90MB / 400MB")
                .contains("Committed:  180MB")
                .contains("Non-heap:   45MB");
    }

    @Test
    void dashboardAddsUpTheMemoryPoolsOfOpenTelemetryOnceWithBothSets() {
        for (String pool : new String[] { "Eden Space", "Tenured Gen" }) {
            addGauge("jvm.memory.used", 30 * MB, "area", "heap", "id", pool);
            addGauge("jvm.memory.used", 30 * MB, "jvm.memory.pool.name", pool, "jvm.memory.type", "heap");
            addGauge("jvm.memory.max", 200 * MB, "area", "heap", "id", pool);
            addGauge("jvm.memory.limit", 200 * MB, "jvm.memory.pool.name", pool, "jvm.memory.type", "heap");
        }

        assertThat(TuiTestHelper.renderToString(new MetricsTab(ctx), 140, 30)).contains("Heap:       60MB / 400MB");
    }

    @Test
    void dashboardShowsNoHeapLimitWhenUnlimited() {
        addGauge("jvm.memory.used", 30 * MB, "jvm.memory.pool.name", "Shenandoah", "jvm.memory.type", "heap");
        addGauge("jvm.memory.limit", -1, "jvm.memory.pool.name", "Shenandoah", "jvm.memory.type", "heap");

        assertThat(TuiTestHelper.renderToString(new MetricsTab(ctx), 140, 30)).contains("Heap:       30MB / - ");
    }

    @Test
    void dashboardDoesNotAddUpTheHeapLimitThatEachGenerationHas() {
        // ZGC: the limit of each generation is the maximum size of the whole heap
        for (String pool : new String[] { "ZGC Young Generation", "ZGC Old Generation" }) {
            addGauge("jvm.memory.used", 30 * MB, "jvm.memory.pool.name", pool, "jvm.memory.type", "heap");
            addGauge("jvm.memory.limit", 400 * MB, "jvm.memory.pool.name", pool, "jvm.memory.type", "heap");
        }
        info.heapMemMax = (long) (400 * MB);

        assertThat(TuiTestHelper.renderToString(new MetricsTab(ctx), 140, 30)).contains("Heap:       60MB / 400MB");
    }

    // ---- Helper methods ----

    private static void assertJvmPanel(String rendered) {
        assertThat(rendered)
                .contains("Heap:       100MB / 400MB")
                .contains("Committed:  200MB")
                .contains("Non-heap:   50MB")
                .contains("CPU (proc): " + String.format("%.1f%%", 12.5));
    }

    private void addMicrometerJvmMeters() {
        addGauge("jvm.memory.used", 100 * MB, "area", "heap", "id", "G1 Old Gen");
        addGauge("jvm.memory.used", 50 * MB, "area", "nonheap", "id", "Metaspace");
        addGauge("jvm.memory.committed", 200 * MB, "area", "heap", "id", "G1 Old Gen");
        addGauge("jvm.memory.max", 400 * MB, "area", "heap", "id", "G1 Old Gen");
        addGauge("jvm.memory.max", -1, "area", "nonheap", "id", "Metaspace");
        addGauge("process.cpu.usage", 0.125);
    }

    // the names and tags of the OpenTelemetry conventions of Micrometer, as Spring Boot registers them with
    // management.observations.conventions=open-telemetry
    private void addOpenTelemetryJvmMeters() {
        addGauge("jvm.memory.used", 100 * MB, "jvm.memory.pool.name", "G1 Old Gen", "jvm.memory.type", "heap");
        addGauge("jvm.memory.used", 50 * MB, "jvm.memory.pool.name", "Metaspace", "jvm.memory.type", "non_heap");
        addGauge("jvm.memory.committed", 200 * MB, "jvm.memory.pool.name", "G1 Old Gen", "jvm.memory.type", "heap");
        addGauge("jvm.memory.limit", 400 * MB, "jvm.memory.pool.name", "G1 Old Gen", "jvm.memory.type", "heap");
        addGauge("jvm.memory.limit", -1, "jvm.memory.pool.name", "Metaspace", "jvm.memory.type", "non_heap");
        addGauge("jvm.cpu.recent_utilization", 0.125);
    }

    private void addGauge(String name, double value, String... tags) {
        MicrometerMeterInfo m = addMeter("gauge", name, null);
        m.value = value;
        for (int i = 0; i < tags.length; i += 2) {
            m.tags.add(new String[] { tags[i], tags[i + 1] });
        }
    }

    private MicrometerMeterInfo addMeter(String type, String name, Long count) {
        MicrometerMeterInfo m = new MicrometerMeterInfo();
        m.type = type;
        m.name = name;
        m.count = count;
        info.meters.add(m);
        return m;
    }

}
