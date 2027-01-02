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
import java.util.regex.Pattern;

import dev.tamboui.layout.Constraint;
import dev.tamboui.layout.Layout;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import dev.tamboui.text.Text;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.block.BorderType;
import dev.tamboui.widgets.block.Borders;
import dev.tamboui.widgets.block.Title;
import dev.tamboui.widgets.paragraph.Paragraph;
import dev.tamboui.widgets.table.Cell;
import dev.tamboui.widgets.table.Row;
import dev.tamboui.widgets.table.Table;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hint;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hintLast;

/**
 * The Tests screen: the Citrus tests run from the run options form (CAMEL-26849), as the Chaos screen has the reports
 * of chaos. Each run with its outcome, how long it took and the action that failed; the selected run in detail, with
 * the error and its cause, the end of the log of the integration that the test started, and the end of the log of the
 * test (the live log while it runs). The tests do not belong to the integration that is selected: the screen shows all.
 */
class TestsTab extends AbstractTableTab {

    // FAILED in a log line, but not the count of the summary when none failed (FAILED:   0 (0.0%))
    private static final Pattern FAILED = Pattern.compile("\\bFAILED\\b(?!:\\s+0\\b)");

    private final CitrusTestRuns runs;
    private boolean detailFocused;
    private int detailScroll;
    // the detail follows the end of the log (tail -f) until scrolled up: while a test runs, and for a passed one;
    // a failed one opens at the top, with its error
    private boolean follow = true;
    // the run the detail shows, and whether it had ended, to follow a run that starts or ends
    private int shownId = -1;
    private boolean shownEnded;
    // the runs shown last, to follow a new run
    private int lastCount;

    TestsTab(MonitorContext ctx) {
        this(ctx, ctx.citrusTestRuns);
    }

    TestsTab(MonitorContext ctx, CitrusTestRuns runs) {
        super(ctx);
        this.runs = runs;
    }

    @Override
    protected int getRowCount() {
        return runs.runs().size();
    }

    @Override
    protected boolean selectsFirstRow() {
        return true;
    }

    @Override
    protected boolean handleTabKeyEvent(KeyEvent ke) {
        if (ke.isKey(KeyCode.TAB)) {
            detailFocused = !detailFocused;
            return true;
        }
        if (detailFocused) {
            if (ke.isPageUp() || ke.isKey(KeyCode.PAGE_UP)) {
                detailScroll = Math.max(0, detailScroll - 10);
                follow = false;
                return true;
            }
            if (ke.isPageDown() || ke.isKey(KeyCode.PAGE_DOWN)) {
                detailScroll += 10;
                return true;
            }
            if (ke.isEnd()) {
                detailScroll = Integer.MAX_VALUE;
                follow = true;
                return true;
            }
            if (ke.isHome()) {
                detailScroll = 0;
                follow = false;
                return true;
            }
        }
        CitrusTestRuns.Run selected = selectedRun();
        if (ke.isChar('r') && selected != null && selected.isEnded()) {
            // the same test again, as a new run
            runs.rerun(selected);
            return true;
        }
        if (ke.isChar('c')) {
            runs.clearEnded();
            tableState.clearSelection();
            detailScroll = 0;
            return true;
        }
        return false;
    }

    @Override
    protected void focusDetail(boolean focused) {
        detailFocused = focused;
    }

    @Override
    protected void scrollDetail(int lines) {
        detailScroll = Math.max(0, detailScroll + lines);
        if (lines < 0) {
            follow = false;
        }
    }

    @Override
    protected void rowClicked() {
        detailScroll = 0;
    }

    @Override
    public void navigateUp() {
        if (detailFocused) {
            detailScroll = Math.max(0, detailScroll - 1);
            follow = false;
        } else {
            super.navigateUp();
            detailScroll = 0;
        }
    }

    @Override
    public void navigateDown() {
        if (detailFocused) {
            detailScroll++;
        } else {
            super.navigateDown();
            detailScroll = 0;
        }
    }

    @Override
    public void render(Frame frame, Rect area) {
        // the tests are not of the selected integration: the screen shows them without one
        List<CitrusTestRuns.Run> list = runs.runs();
        if (list.size() > lastCount) {
            // a new run: follow it
            tableState.select(lastCount);
            detailScroll = 0;
        }
        lastCount = list.size();
        if (!list.isEmpty() && (tableState.selected() == null || tableState.selected() >= list.size())) {
            tableState.select(list.size() - 1);
        }
        renderContent(frame, area, null);
    }

    @Override
    protected void renderContent(Frame frame, Rect area, IntegrationInfo info) {
        List<CitrusTestRuns.Run> list = runs.runs();
        List<Rect> chunks = Layout.vertical()
                .constraints(Constraint.length(Math.min(list.size(), 8) + 3), Constraint.fill())
                .split(area);
        renderTable(frame, chunks.get(0), list);
        renderDetail(frame, chunks.get(1), selectedRun());
    }

    private void renderTable(Frame frame, Rect area, List<CitrusTestRuns.Run> list) {
        List<Row> rows = new ArrayList<>();
        for (CitrusTestRuns.Run run : list) {
            String action = run.failedAction();
            rows.add(Row.from(
                    rightCell(String.valueOf(run.id), 4),
                    Cell.from(Span.styled(run.label(), Style.EMPTY.fg(Theme.accent()))),
                    Cell.from(run.source),
                    Cell.from(Span.styled(statusText(run), statusStyle(run))),
                    rightCell(run.startedAt > 0 ? TuiHelper.formatDurationMs(run.durationMillis()) : "", 8),
                    Cell.from(Span.styled(action != null ? action : "", Theme.error()))));
        }
        if (rows.isEmpty()) {
            rows.add(emptyRow("No tests: run the Citrus tests of an example or folder from its run options (F2)", 6, 1));
        }
        long passed = list.stream().filter(CitrusTestRuns.Run::isPassed).count();
        long ended = list.stream().filter(CitrusTestRuns.Run::isEnded).count();
        List<String> counts = new ArrayList<>();
        if (ended > 0) {
            counts.add(passed + "/" + ended + " passed");
        }
        if (ended < list.size()) {
            counts.add((list.size() - ended) + " to go");
        }
        String title
                = " " + TuiIcons.CITRUS + " Citrus tests" + (counts.isEmpty() ? "" : " [" + String.join(", ", counts) + "]")
                  + " ";
        Style borderStyle = detailFocused ? Theme.muted() : Style.EMPTY.fg(Theme.accent());
        Style titleStyle = detailFocused ? Style.EMPTY.fg(Theme.accent()) : Theme.title();
        Table table = Table.builder()
                .rows(rows)
                .header(Row.from(
                        rightCell("#", 4, Style.EMPTY.bold()),
                        Cell.from(Span.styled("TEST", Style.EMPTY.bold())),
                        Cell.from(Span.styled("OF", Style.EMPTY.bold())),
                        Cell.from(Span.styled("STATUS", Style.EMPTY.bold())),
                        rightCell("TIME", 8, Style.EMPTY.bold()),
                        Cell.from(Span.styled("FAILED ACTION", Style.EMPTY.bold()))))
                .widths(
                        Constraint.length(4),
                        Constraint.percentage(30),
                        Constraint.percentage(20),
                        Constraint.length(12),
                        Constraint.length(8),
                        Constraint.fill())
                .highlightStyle(detailFocused ? Theme.selectionBg().dim() : Theme.selectionBg())
                .highlightSpacing(Table.HighlightSpacing.ALWAYS)
                .block(Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL)
                        .borderStyle(borderStyle)
                        .title(Title.from(Line.from(Span.styled(title, titleStyle)))).build())
                .build();
        lastTableArea = area;
        frame.renderStatefulWidget(table, area, tableState);
        renderScrollbar(frame, table, list.size());
    }

    private void renderDetail(Frame frame, Rect area, CitrusTestRuns.Run run) {
        lastDetailArea = area;
        Style borderStyle = detailFocused ? Style.EMPTY.fg(Theme.accent()) : Theme.muted();
        Style titleStyle = detailFocused ? Theme.title() : Style.EMPTY.fg(Theme.accent());
        List<Line> lines = run != null ? detailLines(run) : List.of(Line.from(Span.styled(" Select a test", Theme.muted())));
        // the steps of the test stay on top, above the lines that scroll
        Line bar = run != null ? CitrusTestSteps.line(run.steps(), area.width() - 2) : null;
        int visible = Math.max(1, area.height() - 2 - (bar != null ? 2 : 0));
        int last = Math.max(0, lines.size() - visible);
        followRun(run);
        detailScroll = follow ? last : Math.min(detailScroll, last);
        List<Line> shown = new ArrayList<>();
        if (bar != null) {
            shown.add(bar);
            shown.add(Line.from(""));
        }
        shown.addAll(lines.subList(detailScroll, Math.min(lines.size(), detailScroll + visible)));
        String title = run != null ? " " + run.file + " " : " Test ";
        frame.renderWidget(
                Paragraph.builder()
                        .text(Text.from(shown))
                        .block(Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL)
                                .borderStyle(borderStyle)
                                .title(Title.from(Line.from(Span.styled(title, titleStyle)))).build())
                        .build(),
                area);
    }

    /**
     * Follows the end of the log of another run, or of the run when it starts or ends: while it runs and when it
     * passed; a failed run shows its error at the top.
     */
    private void followRun(CitrusTestRuns.Run run) {
        if (run == null) {
            return;
        }
        boolean ended = run.isEnded();
        if (run.id != shownId || ended != shownEnded) {
            shownId = run.id;
            shownEnded = ended;
            follow = !ended || run.isPassed();
            detailScroll = 0;
        }
    }

    /** The outcome of a run, why it failed, the logs of the integrations it started, and the end of its own log. */
    static List<Line> detailLines(CitrusTestRuns.Run run) {
        List<Line> lines = new ArrayList<>();
        lines.add(Line.from(
                Span.styled(" " + statusText(run), statusStyle(run).bold()),
                Span.raw("  " + run.label()),
                Span.styled(run.startedAt > 0 ? "  in " + TuiHelper.formatDurationMs(run.durationMillis()) : "",
                        Theme.muted())));
        if (run.dir != null) {
            lines.add(Line.from(Span.styled(" Folder: " + run.dir, Theme.muted())));
        }
        if (run.integration != null) {
            lines.add(Line.from(Span.styled(" Starts the integration " + run.integration, Theme.muted())));
        }
        JsonObject result = run.result;
        if (result != null && !run.isPassed()) {
            JsonObject failed = run.firstResult(true);
            if (failed != null) {
                lines.add(Line.from(Span.raw("")));
                addField(lines, "Failed action", failed.getString("action"), Theme.error().bold());
                addField(lines, "Error", failed.getString("error"), Style.EMPTY);
                addField(lines, "Cause", failed.getString("cause"), Style.EMPTY);
            } else {
                lines.add(Line.from(Span.raw("")));
                addField(lines, "Error", result.getString("error"), Theme.error());
            }
            // in the result of the failed test, or of the run when it has no result of a test, such as after a timeout
            addIntegrationLogs(lines, failed);
            addIntegrationLogs(lines, result);
            String output = result.getString("output");
            if (output != null) {
                lines.add(Line.from(Span.raw("")));
                lines.add(Line.from(Span.styled(" The output of camel test run:", Theme.label())));
                for (String l : output.split("\\R")) {
                    lines.add(Line.from(Span.raw("   " + l)));
                }
            }
        }
        if (result != null) {
            addField(lines, "Stopped after the test", joined(result.getCollection("stopped")), Theme.muted());
            addField(lines, "App", result.getString("app"), Theme.muted());
        }
        List<String> log = run.logTail();
        if (!log.isEmpty()) {
            lines.add(Line.from(Span.raw("")));
            lines.add(Line.from(Span.styled(" The end of the log of the test (" + CitrusTestRuns.RUN_LOG + "):",
                    Theme.label())));
            for (String l : log) {
                lines.add(Line.from(Span.styled("   " + l, logStyle(l))));
            }
        }
        return lines;
    }

    /** The end of the log of each integration that the test started, when the result has them. */
    private static void addIntegrationLogs(List<Line> lines, JsonObject result) {
        JsonArray integrations = result != null ? result.getCollection("integrations") : null;
        if (integrations == null) {
            return;
        }
        for (Object o : integrations) {
            if (o instanceof JsonObject jo && jo.getString("tail") != null) {
                String name = jo.getString("name") != null ? jo.getString("name") : "the integration";
                lines.add(Line.from(Span.raw("")));
                lines.add(Line.from(Span.styled(" The end of the log of " + name + " (pid " + jo.get("pid") + "):",
                        Theme.label())));
                for (String l : jo.getString("tail").split("\\R")) {
                    lines.add(Line.from(Span.raw("   " + l)));
                }
            }
        }
    }

    private static void addField(List<Line> lines, String label, String value, Style style) {
        if (value != null && !value.isBlank()) {
            lines.add(Line.from(Span.styled(" " + label + ": ", Theme.label()), Span.styled(value, style)));
        }
    }

    private static String joined(JsonArray array) {
        if (array == null || array.isEmpty()) {
            return null;
        }
        List<String> items = new ArrayList<>();
        array.forEach(o -> items.add(String.valueOf(o)));
        return String.join(", ", items);
    }

    static Style logStyle(String line) {
        if (line.contains(" ERROR ") || FAILED.matcher(line).find() || line.contains("Exception")) {
            return Theme.error();
        }
        if (line.contains(" WARN ")) {
            return Theme.warning();
        }
        return Style.EMPTY;
    }

    static String statusText(CitrusTestRuns.Run run) {
        return switch (run.status()) {
            case "passed" -> TuiIcons.CHECK + " passed";
            case "running" -> "… running";
            case "queued" -> "  queued";
            default -> TuiIcons.CROSS + " " + run.status();
        };
    }

    private static Style statusStyle(CitrusTestRuns.Run run) {
        return switch (run.status()) {
            case "passed" -> Theme.success();
            case "running" -> Style.EMPTY.fg(Theme.accent());
            case "queued" -> Theme.muted();
            default -> Theme.error();
        };
    }

    private CitrusTestRuns.Run selectedRun() {
        List<CitrusTestRuns.Run> list = runs.runs();
        Integer sel = tableState.selected();
        return sel != null && sel >= 0 && sel < list.size() ? list.get(sel) : null;
    }

    @Override
    public void renderFooter(List<Span> spans) {
        hint(spans, "Esc", "back");
        CitrusTestRuns.Run selected = selectedRun();
        if (selected != null && selected.isEnded()) {
            hint(spans, "r", "run again");
        }
        hint(spans, "c", "clear ended");
        hint(spans, "Tab", detailFocused ? "table" : "detail");
        hintLast(spans, "PgUp/Dn", "scroll");
    }

    @Override
    public Boolean isDetailFocused() {
        return detailFocused;
    }

    @Override
    public SelectionContext getSelectionContext() {
        List<CitrusTestRuns.Run> list = runs.runs();
        if (list.isEmpty()) {
            return null;
        }
        List<String> items = list.stream().map(CitrusTestRuns.Run::label).toList();
        Integer sel = tableState.selected();
        return new SelectionContext("table", items, sel != null ? sel : -1, items.size(), "Tests");
    }

    @Override
    public String description() {
        return "The Citrus tests run from the run options form: outcome, failed action and log of each run";
    }

    @Override
    public String getHelpText() {
        return DocHelper.loadHelpText("tests");
    }

    @Override
    public JsonObject getTableDataAsJson() {
        List<CitrusTestRuns.Run> list = runs.runs();
        if (list.isEmpty()) {
            return null;
        }
        JsonObject answer = new JsonObject();
        answer.put("tab", "Tests");
        JsonArray rows = new JsonArray();
        for (CitrusTestRuns.Run run : list) {
            JsonObject row = new JsonObject();
            row.put("id", run.id);
            row.put("test", run.label());
            row.put("file", run.file);
            row.put("of", run.source);
            row.put("status", run.status());
            row.put("steps", run.stepTracker.toJson(run.isEnded(), run.isPassed()));
            if (run.startedAt > 0) {
                row.put("durationMillis", run.durationMillis());
            }
            if (run.dir != null) {
                row.put("folder", run.dir.toString());
            }
            if (run.integration != null) {
                row.put("integration", run.integration);
            }
            String failure = run.failure();
            if (failure != null) {
                row.put("failure", failure);
            }
            JsonObject failed = run.firstResult(true);
            if (failed != null && failed.getString("cause") != null) {
                row.put("cause", failed.getString("cause"));
            }
            rows.add(row);
        }
        answer.put("rows", rows);
        Integer sel = tableState.selected();
        answer.put("selectedIndex", sel != null ? sel : -1);
        return answer;
    }
}
