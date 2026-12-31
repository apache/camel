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

import dev.tamboui.layout.Constraint;
import dev.tamboui.layout.Layout;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Overflow;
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
import org.apache.camel.dsl.jbang.core.commands.action.CallsComparison;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;
import org.apache.camel.dsl.jbang.core.commands.action.ReplyComparison;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hint;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hintLast;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.truncate;

/**
 * The Replay screen (CAMEL-29031): the report of a replay of recorded messages, as {@code camel cmd replay} makes it.
 * Each message with its outcome, as it is replayed; the selected message in detail, with the calls of the route to
 * external systems as steps, and what is not the same: the value that was recorded and the one of now. The messages can
 * be replayed again, such as after a change of the route, and a value that is different each time can be ignored.
 */
class ReplayTab extends AbstractTableTab {

    // the lines of a difference: where, recorded, now
    private static final int DIFFERENCE_LINES = 3;
    private static final int MAX_STEP = 32;
    private static final String ANSWER = "answer";

    private final MessageReplays replays;
    private boolean detailFocused;
    private int detailScroll;
    private int difference;
    // the detail moves to the selected difference, until it is scrolled
    private boolean showDifference;
    // without a message chosen, the first one that is different is shown
    private boolean chosen;
    private MessageReplays.Run shown;
    // the line of the first difference
    private int firstDifference;

    ReplayTab(MonitorContext ctx) {
        this(ctx, ctx.messageReplays);
    }

    ReplayTab(MonitorContext ctx, MessageReplays replays) {
        super(ctx);
        this.replays = replays;
    }

    private List<Result> results() {
        MessageReplays.Run run = replays.current();
        return run != null ? run.results() : List.of();
    }

    @Override
    protected int getRowCount() {
        return results().size();
    }

    @Override
    protected boolean handleTabKeyEvent(KeyEvent ke) {
        if (ke.isKey(KeyCode.TAB)) {
            detailFocused = !detailFocused;
            return true;
        }
        MessageReplays.Run run = replays.current();
        if (run != null && ke.isChar('r') && run.isEnded()) {
            replays.rerun();
            return true;
        }
        if (run != null && ke.isChar('s') && !run.isEnded()) {
            run.stop();
            return true;
        }
        if (run != null && ke.isChar('e') && run.isEnded() && ctx.changeReplay != null) {
            ctx.changeReplay.accept(run.request());
            return true;
        }
        if (ke.isKey(KeyCode.F8) && ke.hasShift()) {
            askAi();
            return true;
        }
        if (ke.isChar('i')) {
            ignoreSelected();
            return true;
        }
        if (detailFocused) {
            return handleDetailKey(ke);
        }
        if (ke.isPageUp() || ke.isPageDown() || ke.isHome() || ke.isEnd()) {
            // moves in the table
            messageChosen();
        }
        return false;
    }

    private boolean handleDetailKey(KeyEvent ke) {
        if (ke.isPageUp()) {
            scrollDetail(-10);
        } else if (ke.isPageDown()) {
            scrollDetail(10);
        } else if (ke.isHome()) {
            scrollDetail(-detailScroll);
        } else if (ke.isEnd()) {
            showDifference = false;
            detailScroll = Integer.MAX_VALUE;
        } else {
            return false;
        }
        return true;
    }

    /** Leaves the selected difference out, in the report and the next time the messages are replayed. */
    private void ignoreSelected() {
        ReplyComparison.Difference selected = selectedDifference();
        if (selected == null) {
            return;
        }
        // the message stays selected, also when it is now the same
        chosen = true;
        String ignored = replays.ignore(selected);
        if (ctx.notificationCallback != null) {
            ctx.notificationCallback.accept(
                    ignored != null ? "Ignored: " + ignored : "Cannot ignore " + selected.where() + ": no value of its own",
                    ignored == null);
        }
    }

    /** Explain with AI (CAMEL-29095): why the selected message is not as it was recorded. */
    private void askAi() {
        MessageReplays.Run run = replays.current();
        Result result = selectedResult();
        if (ctx.askAiCallback == null || result == null) {
            return;
        }
        if (!ReplayAiPrompt.isDifferent(result)) {
            if (ctx.notificationCallback != null) {
                ctx.notificationCallback.accept("Message " + result.message() + " is not different: ask the AI with F8",
                        false);
            }
            return;
        }
        MessageReplays.Request request = run.request();
        IntegrationInfo info = ctx.data.get().stream()
                .filter(i -> request.pid().equals(i.pid) || request.name().equals(i.name)).findFirst().orElse(null);
        ctx.askAiCallback.ask(ReplayAiPrompt.of(info, run, result, folder(info, request.folder())));
    }

    /** The folder of the recording, relative to the one of the integration when it is in there. */
    private static String folder(IntegrationInfo info, Path folder) {
        Path path = folder.toAbsolutePath().normalize();
        Path dir = info != null ? FormHelper.directory(info).toAbsolutePath().normalize() : null;
        return dir != null && path.startsWith(dir) ? dir.relativize(path).toString() : folder.toString();
    }

    private void messageChosen() {
        chosen = true;
        difference = 0;
        detailScroll = 0;
        showDifference = false;
    }

    @Override
    protected void focusDetail(boolean focused) {
        detailFocused = focused;
    }

    @Override
    protected void scrollDetail(int lines) {
        showDifference = false;
        detailScroll = Math.max(0, detailScroll + lines);
    }

    @Override
    protected void rowClicked() {
        messageChosen();
    }

    @Override
    public void navigateUp() {
        navigate(-1);
    }

    @Override
    public void navigateDown() {
        navigate(1);
    }

    private void navigate(int step) {
        if (!detailFocused) {
            if (step < 0) {
                super.navigateUp();
            } else {
                super.navigateDown();
            }
            messageChosen();
            return;
        }
        Result result = selectedResult();
        int count = result != null ? result.differences().size() : 0;
        if (count < 2 || difference + step < 0 || difference + step >= count) {
            // to the lines above and below the differences
            scrollDetail(step);
        } else {
            difference += step;
            showDifference = true;
        }
    }

    private Result selectedResult() {
        List<Result> results = results();
        Integer selected = tableState.selected();
        return selected != null && selected >= 0 && selected < results.size() ? results.get(selected) : null;
    }

    private ReplyComparison.Difference selectedDifference() {
        Result result = selectedResult();
        return result != null && difference < result.differences().size() ? result.differences().get(difference) : null;
    }

    @Override
    public void render(Frame frame, Rect area) {
        // the report stays when the integration is stopped, or another one is selected
        MessageReplays.Run run = replays.current();
        if (run != shown) {
            boolean again = shown != null && run != null && shown.request().isAgain(run.request());
            shown = run;
            if (!again) {
                tableState.clearSelection();
                messageChosen();
                chosen = false;
            }
        }
        List<Result> results = results();
        Integer selected = tableState.selected();
        if (!chosen) {
            int different = -1;
            for (int i = 0; i < results.size() && different < 0; i++) {
                different = Result.DIFFERENT.equals(results.get(i).status()) ? i : -1;
            }
            tableState.select(Math.max(0, different));
        } else if (selected == null) {
            tableState.select(0);
        }
        Result result = selectedResult();
        difference = Math.max(0, Math.min(difference, result != null ? result.differences().size() - 1 : 0));
        renderContent(frame, area, null);
    }

    @Override
    protected void renderContent(Frame frame, Rect area, IntegrationInfo info) {
        MessageReplays.Run run = replays.current();
        int rows = run != null ? Math.max(1, run.total()) : 1;
        List<Rect> chunks = Layout.vertical()
                .constraints(Constraint.length(Math.min(rows, Math.max(3, area.height() / 3)) + 3), Constraint.fill())
                .split(area);
        renderTable(frame, chunks.get(0), run);
        renderDetail(frame, chunks.get(1), run);
    }

    private void renderTable(Frame frame, Rect area, MessageReplays.Run run) {
        List<Result> results = results();
        List<Row> rows = new ArrayList<>();
        for (Result r : results) {
            long calls = r.steps().stream().filter(s -> s.state() != CallsComparison.State.SAME).count();
            rows.add(Row.from(
                    Cell.from(Span.styled(r.message(), Style.EMPTY.fg(Theme.accent()))),
                    Cell.from(Span.styled(icon(r.status()) + " " + r.status(), style(r.status()))),
                    rightCell(r.differences().isEmpty() ? "" : String.valueOf(r.differences().size()), 7),
                    rightCell(r.steps().isEmpty() ? "" : calls + "/" + r.steps().size(), 7),
                    Cell.from(what(r))));
        }
        if (rows.isEmpty()) {
            rows.add(emptyRow(run == null
                    ? "Nothing replayed: replay recorded messages from the actions (F2)"
                    : run.isEnded() ? "No message was replayed" : "Replaying…", 5, 4));
        }
        Style borderStyle = detailFocused ? Theme.muted() : Style.EMPTY.fg(Theme.accent());
        Style titleStyle = detailFocused ? Style.EMPTY.fg(Theme.accent()) : Theme.title();
        Table table = Table.builder()
                .rows(rows)
                .header(Row.from(
                        Cell.from(Span.styled("MESSAGE", Style.EMPTY.bold())),
                        Cell.from(Span.styled("STATUS", Style.EMPTY.bold())),
                        rightCell("VALUES", 7, Style.EMPTY.bold()),
                        rightCell("CALLS", 7, Style.EMPTY.bold()),
                        Cell.from(Span.styled("WHAT", Style.EMPTY.bold()))))
                .widths(
                        Constraint.length(10),
                        Constraint.length(12),
                        Constraint.length(7),
                        Constraint.length(7),
                        Constraint.fill())
                .highlightStyle(detailFocused ? Theme.selectionBg().dim() : Theme.selectionBg())
                .highlightSpacing(Table.HighlightSpacing.ALWAYS)
                .block(Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL)
                        .borderStyle(borderStyle)
                        .title(Title.from(Line.from(Span.styled(title(run), titleStyle)))).build())
                .build();
        lastTableArea = area;
        frame.renderStatefulWidget(table, area, tableState);
        renderScrollbar(frame, table, results.size());
    }

    /** What was replayed, and how it goes: Replay to orders of shop [1/3 same, 2 to go]. */
    static String title(MessageReplays.Run run) {
        if (run == null) {
            return " " + TuiIcons.TAB_REPLAY + " Replay ";
        }
        List<String> counts = new ArrayList<>();
        long compared = run.same() + run.different();
        if (compared > 0) {
            counts.add(run.same() + "/" + compared + " same");
        }
        if (run.skipped() > 0) {
            counts.add(run.skipped() + " skipped");
        }
        int left = run.total() - run.results().size();
        if (!run.isEnded()) {
            counts.add(left + " to go");
        } else if (left > 0) {
            counts.add(left + " not replayed");
        }
        if (run.isEnded() && run.before() >= 0) {
            counts.add(run.before() + " same before");
        }
        MessageReplays.Request request = run.request();
        return " " + TuiIcons.TAB_REPLAY + " Replay to " + request.route() + " of " + request.name()
               + (counts.isEmpty() ? "" : " [" + String.join(", ", counts) + "]") + " ";
    }

    /** What a message is about in a few words: the HTTP request, why it was skipped, or what is different. */
    private static String what(Result r) {
        List<String> parts = new ArrayList<>();
        if (r.request() != null) {
            parts.add(r.request());
        }
        if (r.reason() != null) {
            parts.add(r.reason());
        }
        if (!r.differences().isEmpty()) {
            parts.add(r.differences().stream().map(ReplyComparison.Difference::where).distinct().limit(5)
                    .reduce((a, b) -> a + ", " + b).orElse(""));
        } else if (!r.changes().isEmpty()) {
            parts.add(text(r.changes().get(0)));
        }
        return truncate(String.join("  ", parts), 200);
    }

    private void renderDetail(Frame frame, Rect area, MessageReplays.Run run) {
        lastDetailArea = area;
        Style borderStyle = detailFocused ? Style.EMPTY.fg(Theme.accent()) : Theme.muted();
        Style titleStyle = detailFocused ? Theme.title() : Style.EMPTY.fg(Theme.accent());
        Result result = selectedResult();
        int width = Math.max(1, area.width() - 2);
        // the calls of the route stay on top, above the lines that scroll
        Line bar = result != null ? steps(result, width) : null;
        List<Line> lines = run != null ? detailLines(run, result, width) : List.of();
        int visible = Math.max(1, area.height() - 2 - (bar != null ? 2 : 0));
        if (showDifference) {
            int top = firstDifference + difference * DIFFERENCE_LINES;
            detailScroll = Math.max(Math.min(detailScroll, top), top + DIFFERENCE_LINES - visible);
        }
        detailScroll = Math.max(0, Math.min(detailScroll, lines.size() - visible));
        List<Line> text = new ArrayList<>();
        if (bar != null) {
            text.add(bar);
            text.add(Line.from(""));
        }
        text.addAll(lines.subList(detailScroll, Math.min(lines.size(), detailScroll + visible)));
        String title = result != null ? " Message " + result.message() + " " : " Message ";
        frame.renderWidget(
                Paragraph.builder()
                        // a line of the report is cut, and why the replay refuses is wrapped
                        .overflow(result == null ? Overflow.WRAP_WORD : Overflow.CLIP)
                        .text(Text.from(text))
                        .block(Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL)
                                .borderStyle(borderStyle)
                                .title(Title.from(Line.from(Span.styled(title, titleStyle)))).build())
                        .build(),
                area);
    }

    private List<Line> detailLines(MessageReplays.Run run, Result result, int width) {
        List<Line> lines = new ArrayList<>();
        if (run.error() != null) {
            // it ends the replay: shown with every message
            run.error().lines().forEach(l -> lines.add(Line.from(Span.styled(" " + l, Theme.error()))));
            lines.add(Line.from(""));
        }
        if (result != null) {
            lines.add(Line.from(
                    Span.styled(" " + icon(result.status()) + " " + result.status(), style(result.status()).bold()),
                    Span.raw(result.request() != null ? "  " + result.request() : ""),
                    Span.styled(result.reason() != null ? "  (" + result.reason() + ")" : "", Theme.muted())));
            if (Result.SAME.equals(result.status()) && result.reason() == null) {
                lines.add(Line.from(Span.styled(result.steps().isEmpty()
                        ? " The answer is as recorded" : " The answer, and what the route sends, are as recorded",
                        Theme.muted())));
            }
            lines.add(Line.from(""));
            firstDifference = lines.size();
            for (int i = 0; i < result.differences().size(); i++) {
                addDifference(lines, result.differences().get(i), i == difference, width);
            }
            result.changes().forEach(c -> lines.add(Line.from(Span.styled(
                    "   " + truncate(text(c), width - 3), Theme.warning()))));
            if (!result.notRestored().isEmpty()) {
                lines.add(Line.from(Span.styled(
                        "   " + truncate("Not given to the route as it was recorded: "
                                         + String.join(", ", result.notRestored()),
                                width - 3),
                        Theme.muted())));
            }
            if (!result.differences().isEmpty() || !result.changes().isEmpty()) {
                lines.add(Line.from(""));
            }
        }
        MessageReplays.Request request = run.request();
        addField(lines, "Recording", home(request.folder()), width);
        if (!"recorded".equals(request.delay())) {
            addField(lines, "Delay", request.delay(), width);
        }
        if (!request.ignore().isEmpty()) {
            addField(lines, "Ignored", String.join(", ", request.ignore()), width);
        }
        return lines;
    }

    /** A folder in the home folder of the user, short: ~/shop/recordings. */
    private static String home(Path folder) {
        Path home = Path.of(System.getProperty("user.home"));
        return folder.startsWith(home) ? Path.of("~").resolve(home.relativize(folder)).toString() : folder.toString();
    }

    private static void addField(List<Line> lines, String label, String value, int width) {
        lines.add(Line.from(Span.styled(" " + label + ": ", Theme.label()),
                Span.styled(truncate(value, Math.max(1, width - label.length() - 3)), Theme.muted())));
    }

    /** A value that is not the same, and the system it was sent to. */
    private static void addDifference(List<Line> lines, ReplyComparison.Difference d, boolean selected, int width) {
        String where = (d.call() != null ? "sent to " + name(d.call()) + ": " : ANSWER + ": ") + d.where();
        int max = Math.max(1, width - 15);
        lines.add(Line.from(
                Span.styled(selected ? " ▸ " : "   ", Style.EMPTY.fg(Theme.accent())),
                Span.styled(truncate(where, width - 3), selected ? Style.EMPTY.bold() : Style.EMPTY)));
        lines.add(Line.from(Span.styled("     recorded  ", Theme.muted()),
                Span.styled(truncate(oneLine(d.recorded()), max), Theme.success())));
        lines.add(Line.from(Span.styled("     now       ", Theme.muted()),
                Span.styled(truncate(oneLine(d.now()), max), Theme.error())));
    }

    static String text(CallsComparison.Change change) {
        return new CallsComparison.Change(name(change.endpoint()), change.kind()).text();
    }

    static String oneLine(String value) {
        return value.strip().replaceAll("\\s+", " ");
    }

    /**
     * The calls to external systems and the answer of the route, as steps: as recorded (✔), with something else sent
     * (✘), not recorded (+), or no longer made (-, with a dotted arrow). Null when a message was not sent, or no calls
     * were recorded.
     */
    static Line steps(Result result, int width) {
        if (result.steps().isEmpty() || Result.SKIPPED.equals(result.status())) {
            return null;
        }
        List<List<Span>> segments = new ArrayList<>();
        int focus = -1;
        for (CallsComparison.Step step : result.steps()) {
            if (focus < 0 && step.state() != CallsComparison.State.SAME) {
                focus = segments.size();
            }
            segments.add(segment(step.state(), stepName(step.endpoint()), segments.isEmpty()));
        }
        boolean answered = result.reason() == null || Result.SAME.equals(result.status());
        boolean same = answered && result.differences().stream().allMatch(d -> d.call() != null);
        if (focus < 0) {
            focus = segments.size();
        }
        segments.add(segment(same ? CallsComparison.State.SAME : CallsComparison.State.DIFFERENT, ANSWER, false));
        return CitrusTestSteps.fit(segments, focus, width);
    }

    private static List<Span> segment(CallsComparison.State state, String name, boolean first) {
        Style style = switch (state) {
            case SAME -> Theme.success();
            case DIFFERENT -> Theme.error();
            case NEW -> Theme.warning();
            case GONE -> Theme.muted();
        };
        String icon = switch (state) {
            case SAME -> "✔ ";
            case DIFFERENT -> "✘ ";
            case NEW -> "+ ";
            case GONE -> "- ";
        };
        List<Span> spans = new ArrayList<>();
        if (!first) {
            spans.add(Span.styled(state == CallsComparison.State.GONE ? " ┄▶ " : " ━▶ ", style));
        }
        spans.add(Span.styled(icon + name, style));
        return spans;
    }

    /** The endpoint of a step, short: kafka:shipping, or http://…/charge for http://payments:8080/charge?a=b. */
    static String stepName(String endpoint) {
        return truncate(name(endpoint).replaceFirst("^(https?://)[^/]+(/.+)$", "$1…$2"), MAX_STEP);
    }

    /** The endpoint without its options: kafka:shipping. */
    static String name(String endpoint) {
        String name = CallsComparison.show(endpoint).replaceFirst("^stub:(//)?", "").replaceFirst("\\?.*$", "");
        return name.startsWith("http") ? name : name.replaceFirst("^([^:]+)://", "$1:");
    }

    private static String icon(String status) {
        return switch (status) {
            case Result.SAME -> TuiIcons.CHECK;
            case Result.DIFFERENT -> TuiIcons.CROSS;
            default -> "-";
        };
    }

    private static Style style(String status) {
        return switch (status) {
            case Result.SAME -> Theme.success();
            case Result.DIFFERENT -> Theme.error();
            default -> Theme.muted();
        };
    }

    @Override
    public void renderFooter(List<Span> spans) {
        hint(spans, "Esc", "back");
        MessageReplays.Run run = replays.current();
        if (run != null && run.isEnded()) {
            hint(spans, "r", "replay again");
            hint(spans, "e", "change");
        } else if (run != null) {
            hint(spans, "s", "stop");
        }
        ReplyComparison.Difference selected = selectedDifference();
        if (selected != null && selected.ignore() != null) {
            hint(spans, "i", "ignore " + truncate(selected.ignore(), 30));
        }
        hint(spans, "Tab", detailFocused ? "messages" : "detail");
        hintLast(spans, "PgUp/Dn", "scroll");
    }

    @Override
    public void renderFKeyHints(List<Span> spans) {
        Result result = selectedResult();
        if (ctx.askAiCallback != null && result != null && ReplayAiPrompt.isDifferent(result)) {
            hint(spans, "Shift+F8", "explain with AI");
        }
    }

    @Override
    public Boolean isDetailFocused() {
        return detailFocused;
    }

    @Override
    public SelectionContext getSelectionContext() {
        List<String> items = results().stream().map(Result::message).toList();
        if (items.isEmpty()) {
            return null;
        }
        Integer selected = tableState.selected();
        return new SelectionContext("table", items, selected != null ? selected : -1, items.size(), "Replay");
    }

    @Override
    public String description() {
        return "The report of a replay of recorded messages: what the route answers and sends compared with the recording";
    }

    @Override
    public String getHelpText() {
        return DocHelper.loadHelpText("replay");
    }

    @Override
    public JsonObject getTableDataAsJson() {
        MessageReplays.Run run = replays.current();
        if (run == null) {
            return null;
        }
        MessageReplays.Request request = run.request();
        JsonObject answer = new JsonObject();
        answer.put("tab", "Replay");
        answer.put("integration", request.name());
        answer.put("folder", request.folder().toString());
        answer.put("delay", request.delay());
        if (!request.ignore().isEmpty()) {
            answer.put("ignore", new JsonArray(request.ignore()));
        }
        if (!request.messages().isEmpty()) {
            answer.put("messagesReplayed", new JsonArray(request.messages()));
        }
        answer.put("running", !run.isEnded());
        answer.put("recorded", run.total());
        if (run.error() != null) {
            answer.put("error", run.error());
        }
        JsonObject report = MessageReplay.json(request.route(), run.results());
        // the results are the rows of this screen
        answer.put("rows", report.remove("results"));
        answer.putAll(report);
        Integer selected = tableState.selected();
        answer.put("selectedIndex", selected != null ? selected : -1);
        return answer;
    }
}
