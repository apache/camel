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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
import dev.tamboui.tui.event.TextEditing;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.block.BorderType;
import dev.tamboui.widgets.block.Borders;
import dev.tamboui.widgets.block.Title;
import dev.tamboui.widgets.input.TextArea;
import dev.tamboui.widgets.input.TextAreaState;
import dev.tamboui.widgets.paragraph.Paragraph;
import org.apache.camel.util.json.JsonObject;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hint;

/**
 * Transform: works out a data mapping by trying it. Three panes, as other mapping tools have them: the sample message
 * (before), the script, and what the script makes of the sample (after). The script runs as the user types, in the
 * selected integration or else in a local scratch context, with the same evaluation as the AI tool
 * camel_eval_expression ({@link TransformRun}), so the user and the AI see the same answer.
 */
class TransformTab extends AbstractTab {

    /** The panes, in the order Tab moves through them. */
    enum Pane {
        BEFORE,
        SCRIPT,
        AFTER
    }

    /** Below this width the script is a strip on top, with before and after side by side below it. */
    static final int WIDE = 100;

    /** A sample file larger than this is not loaded: a sample is a message, not a data set. */
    static final long MAX_SAMPLE_BYTES = 512 * 1024;

    private static final String EDITED = " (edited)";

    private final TextAreaState sample = new TextAreaState();
    private final TextAreaState script = new TextAreaState();
    private final FolderBrowser fileBrowser = new FolderBrowser();
    private final TransformRun run;

    private Pane focus = Pane.SCRIPT;
    private int language;
    private String sampleSource;
    private String notice;
    private int afterScroll;

    TransformTab(MonitorContext ctx) {
        this(ctx, null);
    }

    /** With the evaluation the tests give, or null for the real one. */
    TransformTab(MonitorContext ctx, TransformRun.Evaluator evaluator) {
        super(ctx);
        this.run = new TransformRun(ctx, evaluator);
    }

    TransformRun run() {
        return run;
    }

    Pane focus() {
        return focus;
    }

    String language() {
        return TransformRun.LANGUAGES.get(language);
    }

    @Override
    public String description() {
        return "Try an expression on a sample message: the sample, the script and its output side by side";
    }

    @Override
    public String getHelpText() {
        return DocHelper.loadHelpText("transform");
    }

    @Override
    public boolean isTextInputActive() {
        return fileBrowser.isVisible() || focus != Pane.AFTER;
    }

    @Override
    public boolean claimsKey(KeyEvent ke) {
        // Ctrl+F loads a sample from a file, as in Send Message; elsewhere it browses the integration's files
        return ke.hasCtrl() && ke.isCharIgnoreCase('f');
    }

    @Override
    public boolean handlePaste(String text) {
        if (fileBrowser.isVisible() || text == null) {
            return fileBrowser.isVisible();
        }
        if (focus == Pane.AFTER) {
            // a paste is a sample: there is nothing to paste into in the output
            focus = Pane.BEFORE;
        }
        TextAreaState target = focus == Pane.BEFORE ? sample : script;
        target.insert(text);
        if (focus == Pane.BEFORE) {
            sampleEdited();
        }
        edited();
        return true;
    }

    @Override
    public void onTabSelected() {
        run.runSoon(request());
    }

    @Override
    public void onIntegrationChanged() {
        // the same script on the same sample, now in the integration that is selected
        run.runSoon(request());
    }

    @Override
    public boolean handleEscape() {
        if (fileBrowser.isVisible()) {
            fileBrowser.close();
            return true;
        }
        return false;
    }

    @Override
    public boolean handleKeyEvent(KeyEvent ke) {
        if (fileBrowser.isVisible()) {
            return fileBrowser.handleKeyEvent(ke);
        }
        if (ke.code() == KeyCode.TAB || ke.isFocusNext() || ke.isFocusPrevious()) {
            int step = ke.isFocusPrevious() || ke.hasShift() ? -1 : 1;
            focus = Pane.values()[(focus.ordinal() + step + Pane.values().length) % Pane.values().length];
            return true;
        }
        if (ke.isKey(KeyCode.F5)) {
            run.runNow(request());
            return true;
        }
        if (ke.hasCtrl() && ke.isCharIgnoreCase('f')) {
            openFileBrowser();
            return true;
        }
        boolean left = ke.code() == KeyCode.LEFT || ke.isLeft();
        if (ke.hasCtrl() && (left || ke.code() == KeyCode.RIGHT || ke.isRight())) {
            int count = TransformRun.LANGUAGES.size();
            language = (language + (left ? -1 : 1) + count) % count;
            run.runNow(request());
            return true;
        }
        if (focus == Pane.AFTER) {
            return scrollAfter(ke);
        }
        TextAreaState target = focus == Pane.BEFORE ? sample : script;
        String before = target.text();
        if (ke.isConfirm()) {
            target.insert('\n');
        } else {
            TextEditing.handle(target, ke, Overflow.WRAP_CHARACTER);
        }
        if (!before.equals(target.text())) {
            if (focus == Pane.BEFORE) {
                sampleEdited();
            }
            edited();
        }
        return true;
    }

    /** A sample loaded from a file and then changed is no longer the file, but still says where it came from. */
    private void sampleEdited() {
        if (sampleSource != null && !sampleSource.endsWith(EDITED)) {
            sampleSource += EDITED;
        }
    }

    private boolean scrollAfter(KeyEvent ke) {
        if (ke.isUp()) {
            afterScroll = Math.max(0, afterScroll - 1);
        } else if (ke.isDown()) {
            afterScroll++;
        } else if (ke.isKey(KeyCode.PAGE_UP)) {
            afterScroll = Math.max(0, afterScroll - 10);
        } else if (ke.isKey(KeyCode.PAGE_DOWN)) {
            afterScroll += 10;
        } else if (ke.isKey(KeyCode.HOME)) {
            afterScroll = 0;
        } else {
            return false;
        }
        return true;
    }

    private void edited() {
        notice = null;
        run.runSoon(request());
    }

    /** What to evaluate now: the script in the chosen language on the sample. */
    TransformRun.Request request() {
        return new TransformRun.Request(language(), script.text(), sample.text());
    }

    private void openFileBrowser() {
        fileBrowser.setFileSelectMode(true);
        fileBrowser.setOnSelect(path -> loadSample(Path.of(path)));
        Path dir = selectedSourceDirectory();
        String start = dir != null ? dir.toString() : TuiSettings.load().getDefaultFolder();
        fileBrowser.open(start != null ? start : System.getProperty("user.dir"));
    }

    /** Loads a file as the sample; a file that cannot be read, or is too large for a sample, says so instead. */
    void loadSample(Path file) {
        try {
            long size = Files.size(file);
            if (size > MAX_SAMPLE_BYTES) {
                notice = file.getFileName() + " is " + FilesBrowser.formatFileSize(size)
                         + ": too large for a sample (up to " + FilesBrowser.formatFileSize(MAX_SAMPLE_BYTES) + ")";
                return;
            }
            sample.setText(Files.readString(file));
            sampleSource = file.getFileName().toString();
            notice = null;
            focus = Pane.SCRIPT;
            run.runNow(request());
        } catch (IOException | RuntimeException e) {
            notice = "Cannot read " + file + ": " + e.getMessage();
        }
    }

    @Override
    public boolean setInputValue(String field, String value) {
        String text = value != null ? value : "";
        switch (field.toLowerCase(Locale.ROOT)) {
            case "sample", "body" -> {
                sample.setText(text);
                sampleSource = null;
                focus = Pane.SCRIPT;
            }
            case "script", "expression" -> {
                script.setText(text);
                focus = Pane.SCRIPT;
            }
            case "language" -> {
                int index = TransformRun.LANGUAGES.indexOf(text.strip().toLowerCase(Locale.ROOT));
                if (index < 0) {
                    return false;
                }
                language = index;
            }
            default -> {
                return false;
            }
        }
        run.runNow(request());
        return true;
    }

    @Override
    public JsonObject getTableDataAsJson() {
        JsonObject root = new JsonObject();
        root.put("language", language());
        root.put("languages", new ArrayList<>(TransformRun.LANGUAGES));
        root.put("sample", sample.text());
        if (sampleSource != null) {
            root.put("sampleFile", sampleSource);
        }
        root.put("script", script.text());
        root.put("focus", focus.name().toLowerCase(Locale.ROOT));
        if (notice != null) {
            root.put("notice", notice);
        }
        if (run.isRunning()) {
            root.put("running", true);
        }
        JsonObject answer = run.answer();
        if (answer != null) {
            root.put("answer", answer);
            root.put("elapsed", run.elapsed());
        }
        return root;
    }

    // ---- Rendering ----

    @Override
    public void render(Frame frame, Rect area) {
        if (area.height() < 6 || area.width() < 20) {
            return;
        }
        List<Rect> rows = Layout.vertical()
                .constraints(Constraint.length(1), Constraint.fill())
                .split(area);
        renderBreadcrumb(frame, rows.get(0));
        Rect body = rows.get(1);
        if (area.width() >= WIDE) {
            List<Rect> cols = Layout.horizontal()
                    .constraints(paneWeights())
                    .split(body);
            renderSample(frame, cols.get(0));
            renderScript(frame, cols.get(1));
            renderAfter(frame, cols.get(2));
        } else {
            int scriptHeight = focus == Pane.SCRIPT
                    ? Math.min(Math.max(3, script.lineCount() + 2), Math.max(3, body.height() / 2))
                    : 3;
            List<Rect> parts = Layout.vertical()
                    .constraints(Constraint.length(scriptHeight), Constraint.fill())
                    .split(body);
            renderScript(frame, parts.get(0));
            List<Rect> cols = Layout.horizontal()
                    .constraints(focus == Pane.BEFORE ? Constraint.fill(3) : Constraint.fill(2),
                            focus == Pane.AFTER ? Constraint.fill(3) : Constraint.fill(2))
                    .split(parts.get(1));
            renderSample(frame, cols.get(0));
            renderAfter(frame, cols.get(1));
        }
        if (fileBrowser.isVisible()) {
            fileBrowser.render(frame, area);
        }
    }

    /** The pane with the focus gets the most room: mostly the script, with its output live beside it. */
    private Constraint[] paneWeights() {
        return switch (focus) {
            case BEFORE -> new Constraint[] { Constraint.fill(5), Constraint.fill(4), Constraint.fill(4) };
            case SCRIPT -> new Constraint[] { Constraint.fill(3), Constraint.fill(5), Constraint.fill(4) };
            case AFTER -> new Constraint[] { Constraint.fill(3), Constraint.fill(4), Constraint.fill(6) };
        };
    }

    private void renderBreadcrumb(Frame frame, Rect area) {
        List<Span> spans = new ArrayList<>();
        spans.add(Span.styled(" sample ", Theme.muted()));
        spans.add(Span.raw(sampleSource != null ? sampleSource : sample.text().isBlank() ? "(none)" : "typed"));
        spans.add(Span.styled("  ›  ", Theme.muted()));
        spans.add(Span.styled("[" + language() + "]", Style.EMPTY.fg(Theme.accent()).bold()));
        spans.add(Span.styled("  ›  in ", Theme.muted()));
        spans.add(Span.raw(whereLabel()));
        if (notice != null) {
            spans.add(Span.styled("   " + notice, Theme.error()));
        }
        frame.renderWidget(Paragraph.from(Line.from(spans)), area);
    }

    /** Where the script runs: the selected integration, or a local scratch context when none is selected. */
    private String whereLabel() {
        IntegrationInfo info = ctx.findSelectedIntegration();
        if (info != null && TransformRun.pidOf(ctx.selectedPid) != null) {
            return info.name != null ? info.name : "pid " + ctx.selectedPid;
        }
        return "a local scratch context";
    }

    private void renderSample(Frame frame, Rect area) {
        String title = sampleSource != null ? " Before · " + sampleSource + " " : " Before ";
        renderEditor(frame, area, sample, Pane.BEFORE, title,
                "Type or paste a sample message, or Ctrl+F to load a file");
    }

    private void renderScript(Frame frame, Rect area) {
        renderEditor(frame, area, script, Pane.SCRIPT, " Script · " + language() + " ",
                TransformRun.placeholder(language()));
    }

    private void renderEditor(
            Frame frame, Rect area, TextAreaState state, Pane pane, String title, String placeholder) {
        boolean focused = focus == pane && !fileBrowser.isVisible();
        Block block = Block.builder()
                .title(Title.from(title))
                .borders(Borders.ALL)
                .borderType(BorderType.ROUNDED)
                .borderStyle(ctx.paneBorder(focused))
                .build();
        Rect inner = block.inner(area);
        frame.renderWidget(block, area);
        TextArea textArea = TextArea.builder()
                .cursorStyle(Style.EMPTY.reversed())
                .placeholder(placeholder)
                .placeholderStyle(Theme.muted())
                // a sample is often JSON on one line: wrapped, all of it shows, not just its tail
                .overflow(Overflow.WRAP_CHARACTER)
                .build();
        if (focused) {
            textArea.renderWithCursor(inner, frame.buffer(), state, frame);
        } else {
            textArea.render(inner, frame.buffer(), state);
        }
    }

    private void renderAfter(Frame frame, Rect area) {
        boolean focused = focus == Pane.AFTER && !fileBrowser.isVisible();
        Block block = Block.builder()
                .title(Title.from(afterTitle()))
                .borders(Borders.ALL)
                .borderType(BorderType.ROUNDED)
                .borderStyle(ctx.paneBorder(focused))
                .build();
        List<Line> lines = TransformRun.afterLines(run.answer(), script.text().isBlank());
        afterScroll = Math.min(afterScroll, Math.max(0, lines.size() - 1));
        frame.renderWidget(Paragraph.builder()
                .text(Text.from(lines))
                .overflow(Overflow.WRAP_WORD)
                .scroll(afterScroll)
                .block(block)
                .build(), area);
    }

    private String afterTitle() {
        if (run.isRunning()) {
            return " After · running… ";
        }
        JsonObject answer = run.answer();
        if (answer == null) {
            return " After ";
        }
        if ("ok".equals(answer.getString("status"))) {
            return " After · " + TuiIcons.OK + " " + run.elapsed() + " ms ";
        }
        return " After · " + TuiIcons.FAIL + " error ";
    }

    @Override
    public void renderFooter(List<Span> spans) {
        if (fileBrowser.isVisible()) {
            fileBrowser.renderFooter(spans);
            return;
        }
        hint(spans, "Tab", "pane");
        hint(spans, "F5", "run");
        hint(spans, TuiIcons.HINT_CTRL_H, "language");
        hint(spans, "Ctrl+F", "sample file");
        if (focus == Pane.AFTER) {
            hint(spans, "↑↓", "scroll");
        }
    }
}
