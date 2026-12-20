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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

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
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hint;

/**
 * Transform: works out a data mapping by trying it. Three panes, as other mapping tools have them: the input of a step
 * (before), its script, and what the script makes of it (after). A mapping has steps, as a route has them: unmarshal
 * with a data format, a script in a language, marshal; the first step gets the sample, each next one the output of the
 * one before. The steps run as the user types, in the selected integration or else in a local scratch context, with the
 * evaluation of the AI tools camel_eval_expression and camel_eval_dataformat ({@link TransformRun}), so the user and
 * the AI see the same answer.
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
    private final TransformSteps steps = new TransformSteps();
    private final FolderBrowser fileBrowser = new FolderBrowser();
    private final TransformDiffPopup diffPopup = new TransformDiffPopup();
    /** The steps Ctrl+S writes into the route, while their diff waits for Enter; or null. */
    private TransformRoute.Change pendingChange;
    private final TransformAiFix aiFix = new TransformAiFix();
    /** The script the AI fixed, while its diff waits for Enter (confirm) or it is typed (live); or null. */
    private TransformAiFix.Proposal fix;
    private String fixOld;
    private EditReplay replay;
    private final TransformRun run;

    private Pane focus = Pane.SCRIPT;
    private String sampleSource;
    /** The message of the integration the sample came from (t in History or Errors), or null. */
    private TransformRun.Sample message;
    private String notice;
    private int beforeScroll;
    private int afterScroll;
    // F7: the After pane shows what the step changed, the diff of its input and its output
    private boolean diff;
    /** The step that Ctrl+D removes when pressed again, as it has a script; -1 for none. */
    private int removeArmed = -1;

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

    TransformSteps steps() {
        return steps;
    }

    Pane focus() {
        return focus;
    }

    @Override
    public String description() {
        return "Try a mapping on a sample message: unmarshal, script and marshal steps, with the input, the script and"
               + " the output of a step side by side";
    }

    @Override
    public String getHelpText() {
        return DocHelper.loadHelpText("transform");
    }

    @Override
    public boolean isTextInputActive() {
        return fileBrowser.isVisible() || focus == Pane.SCRIPT || focus == Pane.BEFORE && steps.selectedIndex() == 0;
    }

    @Override
    public boolean claimsKey(KeyEvent ke) {
        // Ctrl+F loads a sample from a file, as in Send Message; elsewhere it browses the integration's files.
        // Ctrl+S writes the steps into the route, as the source editor saves with it
        return ke.hasCtrl() && (ke.isCharIgnoreCase('f') || ke.isCharIgnoreCase('s'));
    }

    @Override
    public boolean handlePaste(String text) {
        if (fileBrowser.isVisible() || text == null) {
            return fileBrowser.isVisible();
        }
        if (focus == Pane.SCRIPT) {
            steps.selected().script().insert(text);
        } else {
            // a paste outside the script is a sample, the input of the first step
            steps.select(1);
            focus = Pane.BEFORE;
            sample.insert(text);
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
        // the same steps on the same sample, now in the integration that is selected
        run.runSoon(request());
    }

    @Override
    public boolean handleEscape() {
        if (replay != null) {
            cancelReplay();
            return true;
        }
        if (diffPopup.isVisible()) {
            diffPopup.close();
            decided(false);
            return true;
        }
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
        if (replay != null) {
            // the AI's fix is being typed: Esc cancels it (handleEscape), other keys wait for it
            return true;
        }
        if (diffPopup.isVisible()) {
            Boolean confirmed = diffPopup.handleKeyEvent(ke);
            if (confirmed != null) {
                decided(confirmed);
            }
            return true;
        }
        if (ke.isKey(KeyCode.F8) && ke.hasShift()) {
            askAiToFix();
            return true;
        }
        boolean removing = ke.hasCtrl() && ke.isCharIgnoreCase('d');
        if (!removing) {
            removeArmed = -1;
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
        if (ke.isKey(KeyCode.F7)) {
            diff = !diff;
            afterScroll = 0;
            return true;
        }
        if (ke.hasCtrl() && handleStepKey(ke)) {
            return true;
        }
        if (focus == Pane.AFTER) {
            afterScroll = scroll(ke, afterScroll);
            return true;
        }
        if (focus == Pane.BEFORE && steps.selectedIndex() > 0) {
            // the input of a later step is the output of the one before: it is read, not typed
            int scrolled = scroll(ke, beforeScroll);
            if (scrolled == beforeScroll && ke.code() == KeyCode.CHAR) {
                notice = "Before is the output of step " + steps.selectedIndex()
                         + ": the sample is the input of step 1 (Ctrl+←)";
            }
            beforeScroll = scrolled;
            return true;
        }
        editText(ke);
        return true;
    }

    /** The keys of the steps: Ctrl+F, Ctrl+S, Ctrl+Left/Right, Ctrl+Up/Down, Ctrl+N and Ctrl+D. */
    private boolean handleStepKey(KeyEvent ke) {
        if (ke.isCharIgnoreCase('f')) {
            openFileBrowser();
        } else if (ke.isCharIgnoreCase('s')) {
            writeIntoRoute();
        } else if (ke.code() == KeyCode.LEFT || ke.isLeft() || ke.code() == KeyCode.RIGHT || ke.isRight()) {
            boolean left = ke.code() == KeyCode.LEFT || ke.isLeft();
            if (steps.move(left ? -1 : 1)) {
                stepChanged();
            }
        } else if (ke.code() == KeyCode.UP || ke.code() == KeyCode.DOWN) {
            steps.cycleKind(ke.code() == KeyCode.UP ? -1 : 1);
            notice = null;
            run.runNow(request());
        } else if (ke.isCharIgnoreCase('n')) {
            steps.add();
            focus = Pane.SCRIPT;
            stepChanged();
            run.runSoon(request());
        } else if (ke.isCharIgnoreCase('d')) {
            removeStep();
        } else {
            return false;
        }
        return true;
    }

    private void removeStep() {
        int index = steps.selectedIndex();
        if (steps.size() == 1) {
            notice = "The only step: there is nothing to remove";
            return;
        }
        if (!steps.selected().script().text().isBlank() && removeArmed != index) {
            removeArmed = index;
            notice = "Ctrl+D again removes step " + (index + 1) + " (" + steps.selected().step().label() + ")";
            return;
        }
        removeArmed = -1;
        steps.remove();
        stepChanged();
        run.runNow(request());
    }

    private void stepChanged() {
        notice = null;
        beforeScroll = 0;
        afterScroll = 0;
    }

    private void editText(KeyEvent ke) {
        TextAreaState target = focus == Pane.BEFORE ? sample : steps.selected().script();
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
    }

    private static int scroll(KeyEvent ke, int offset) {
        if (ke.isUp()) {
            return Math.max(0, offset - 1);
        } else if (ke.isDown()) {
            return offset + 1;
        } else if (ke.isKey(KeyCode.PAGE_UP)) {
            return Math.max(0, offset - 10);
        } else if (ke.isKey(KeyCode.PAGE_DOWN)) {
            return offset + 10;
        } else if (ke.isKey(KeyCode.HOME)) {
            return 0;
        }
        return offset;
    }

    /** A sample loaded from a file and then changed is no longer the file, but still says where it came from. */
    private void sampleEdited() {
        if (sampleSource != null && !sampleSource.endsWith(EDITED)) {
            sampleSource += EDITED;
        }
    }

    private void edited() {
        notice = null;
        run.runSoon(request());
    }

    /** What to run now: the steps on the sample, with the headers and variables of its message. */
    TransformRun.Request request() {
        return message != null
                ? new TransformRun.Request(steps.toRun(), sample.text(), message.headers(), message.variables())
                : new TransformRun.Request(steps.toRun(), sample.text());
    }

    /**
     * Tries the steps on a message of the integration (t on a step in History, or on an error in Errors): its body is
     * the sample, and its headers and variables go with it, as the route has them.
     */
    void trySample(TransformRun.Sample sample) {
        this.sample.setText(sample.body() != null ? sample.body() : "");
        // the route file of the message is in the folder of the integration it came from (the selected one)
        IntegrationInfo info = ctx.findSelectedIntegration();
        message = sample.place() != null && info != null && info.directory != null
                ? sample.withPlace(sample.place().withDirectory(info.directory)) : sample;
        sampleSource = sample.from();
        steps.select(1);
        focus = Pane.SCRIPT;
        stepChanged();
        run.runNow(request());
    }

    /**
     * Ctrl+S: the steps written into the route the message came from, before the step it was at, shown as a diff to
     * confirm (CAMEL-28613). A sample of no message, or steps that fail, say why instead.
     */
    void writeIntoRoute() {
        if (message == null || message.place() == null) {
            notice = "Ctrl+S writes the steps into the route of a message: take one with t in History or Errors";
            return;
        }
        String why = notReadyToWrite();
        if (why != null) {
            notice = why;
            return;
        }
        try {
            TransformRoute.Change change = TransformRoute.change(message.place(), steps.toRun());
            pendingChange = change;
            diffPopup.open("Write " + change.count() + (change.count() == 1 ? " step" : " steps") + " into "
                           + change.file().getFileName() + " before " + message.place().nodeId() + " (line "
                           + change.line() + ")",
                    change.before(), change.after(), "write");
        } catch (IllegalArgumentException | IOException e) {
            notice = e.getMessage();
        }
    }

    /** Why the steps are not ready to be written: one runs, has not run or fails; null when all ran fine. */
    private String notReadyToWrite() {
        if (run.isRunning()) {
            return "The steps are running: Ctrl+S again when they are done";
        }
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).step().isEmpty()) {
                continue;
            }
            JsonObject answer = run.answer(i);
            if (answer == null) {
                return "Step " + (i + 1) + " has not run: F5 runs the steps";
            }
            if (!"ok".equals(answer.getString("status"))) {
                return "Step " + (i + 1) + " fails: make it work before it goes into the route";
            }
        }
        return null;
    }

    /** Enter (true) or Esc (false) on the diff: of the steps to write into the route, or of the AI's fix. */
    private void decided(boolean confirmed) {
        if (pendingChange != null) {
            TransformRoute.Change change = pendingChange;
            pendingChange = null;
            if (confirmed) {
                write(change);
            }
        } else if (fix != null) {
            TransformAiFix.Proposal proposal = fix;
            fix = null;
            if (confirmed) {
                applyFix(proposal);
            } else {
                proposal.decided().complete(false);
            }
        }
    }

    /**
     * Shift+F8: asks the AI to fix the script of the selected step, with its input, its script and what it gives or the
     * error (CAMEL-28614). The question waits in the AI panel for the user to add to it and send it.
     */
    void askAiToFix() {
        if (ctx.askAiCallback == null) {
            notice = "Fix with AI needs the AI panel (F8)";
            return;
        }
        int index = steps.selectedIndex();
        String input = run.input(index);
        if (input == null && index == 0) {
            input = sample.text();
        }
        ctx.transformFixOffered = true;
        ctx.askAiCallback.ask(TransformAiFix.prompt(
                index + 1, steps.selected().step(), input, run.answer(index),
                message != null ? message.headers() : null, whereLabel()));
    }

    /**
     * Takes the script the AI fixed (it waits on the tool thread) to show or apply it, following the /write mode of the
     * AI panel: confirm shows the diff of the script, auto applies it, live types it into the script pane.
     */
    JsonObject proposeFix(int step, String script, McpFacade.WriteMode mode) {
        JsonObject result = new JsonObject();
        result.put("step", step);
        if (step < 1 || step > steps.size()) {
            result.put("status", "error");
            result.put("message", "There is no step " + step + ": the Transform tab has steps 1 to " + steps.size());
            return result;
        }
        if (!aiFix.propose(step, script, mode)) {
            result.put("status", "rejected");
            result.put("message", "The user rejected the new script of step " + step + "; the step is unchanged and"
                                  + " nothing is pending. Do not retry unless the user asks for it.");
            return result;
        }
        // the step runs with the new script: what it gives is the answer (the run started when it was applied)
        long until = MonotonicClock.millis() + TimeUnit.SECONDS.toMillis(30);
        while (run.isRunning() && MonotonicClock.millis() < until) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        result.put("status", "applied");
        JsonObject answer = run.answer(step - 1);
        if (answer != null) {
            result.put("answer", answer);
        }
        return result;
    }

    /** On the UI thread: takes a fix the AI handed back, and types the one of live mode. */
    private void takeFix() {
        TransformAiFix.Proposal proposal = aiFix.take();
        if (proposal != null) {
            startFix(proposal);
        }
        if (replay != null) {
            replay.tick(MonotonicClock.millis());
            if (replay.phase() == EditReplay.Phase.FINISHED) {
                replay = null;
                TransformAiFix.Proposal typed = fix;
                fix = null;
                applyFix(typed);
            }
        }
    }

    private void startFix(TransformAiFix.Proposal proposal) {
        if (proposal.step() < 1 || proposal.step() > steps.size() || fix != null || pendingChange != null) {
            proposal.decided().complete(false);
            return;
        }
        steps.select(proposal.step());
        stepChanged();
        focus = Pane.SCRIPT;
        TextAreaState script = steps.selected().script();
        String old = script.text();
        switch (proposal.mode()) {
            case AUTO -> applyFix(proposal);
            case LIVE -> {
                fix = proposal;
                fixOld = old;
                replay = new EditReplay();
                replay.start(TransformAiFix.editor(script, () -> replay != null),
                        EditDiff.hunks(old.lines().toList(), proposal.script().lines().toList(), 3));
            }
            default -> {
                fix = proposal;
                diffPopup.open("AI fixes the script of step " + proposal.step() + " ("
                               + steps.selected().step().label() + ")",
                        old, proposal.script(), "apply");
            }
        }
    }

    /** Puts the fixed script in its step and runs the steps, unless the tool gave up waiting meanwhile. */
    private void applyFix(TransformAiFix.Proposal proposal) {
        if (proposal.decided().isDone()) {
            if (fixOld != null && replay == null) {
                // typed after the tool gave up: back to the script it had
                steps.get(proposal.step() - 1).script().setText(fixOld);
            }
            fixOld = null;
            return;
        }
        steps.get(proposal.step() - 1).script().setText(proposal.script());
        fixOld = null;
        notice = null;
        run.runNow(request());
        proposal.decided().complete(true);
    }

    /** Esc while the AI's fix is typed: the script it had, and the AI is told the user rejected it. */
    private void cancelReplay() {
        replay.abort();
        replay = null;
        TransformAiFix.Proposal proposal = fix;
        fix = null;
        steps.get(proposal.step() - 1).script().setText(fixOld);
        fixOld = null;
        proposal.decided().complete(false);
        run.runNow(request());
    }

    /** Writes the confirmed change, unless the file changed since it was shown. */
    private void write(TransformRoute.Change change) {
        try {
            String now = Files.readString(change.file(), StandardCharsets.UTF_8);
            if (!now.equals(change.before())) {
                notice = change.file().getFileName() + " changed since the diff was shown: Ctrl+S again";
                return;
            }
            Files.writeString(change.file(), change.after(), StandardCharsets.UTF_8);
            IntegrationInfo info = ctx.findSelectedIntegration();
            String then = info != null && info.devMode
                    ? ": the integration reloads it" : ": restart the integration to use them";
            notice = null;
            if (ctx.notificationCallback != null) {
                ctx.notificationCallback.accept("Wrote " + change.count() + (change.count() == 1 ? " step" : " steps")
                                                + " into " + change.file().getFileName() + then,
                        false);
            }
        } catch (IOException e) {
            notice = "Cannot write " + change.file() + ": " + e.getMessage();
        }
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
            message = null;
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
                message = null;
            }
            case "script", "expression" -> {
                steps.selected().script().setText(text);
                focus = Pane.SCRIPT;
            }
            case "kind", "language" -> {
                if (!steps.setKind(text)) {
                    return false;
                }
            }
            case "step" -> {
                try {
                    if (!steps.select(Integer.parseInt(text.strip()))) {
                        return false;
                    }
                } catch (NumberFormatException e) {
                    return false;
                }
                stepChanged();
            }
            case "steps" -> {
                try {
                    steps.setAll(text);
                } catch (IllegalArgumentException e) {
                    notice = e.getMessage();
                    return false;
                }
                stepChanged();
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
        root.put("sample", sample.text());
        if (message != null) {
            root.put("sampleFrom", sampleSource);
            if (message.headers() != null && !message.headers().isEmpty()) {
                root.put("headers", new JsonObject(message.headers()));
            }
            if (message.variables() != null && !message.variables().isEmpty()) {
                root.put("variables", new JsonObject(message.variables()));
            }
        } else if (sampleSource != null) {
            root.put("sampleFile", sampleSource);
        }
        JsonArray list = new JsonArray();
        for (int i = 0; i < steps.size(); i++) {
            TransformRun.Step step = steps.get(i).step();
            JsonObject jo = new JsonObject();
            jo.put("kind", step.kind());
            jo.put("script", step.script());
            JsonObject answer = run.answer(i);
            if (answer != null) {
                jo.put("answer", answer);
            }
            list.add(jo);
        }
        root.put("steps", list);
        root.put("step", steps.selectedIndex() + 1);
        root.put("kinds", new ArrayList<>(TransformRun.KINDS));
        root.put("focus", focus.name().toLowerCase(Locale.ROOT));
        if (notice != null) {
            root.put("notice", notice);
        }
        if (message != null && message.place() != null) {
            root.put("place", message.place().location());
        }
        if (diff) {
            // F7: what the selected step changed, as the After pane shows it
            List<EditDiff.DiffEntry> changes
                    = TransformDiff.of(run.input(steps.selectedIndex()), run.answer(steps.selectedIndex()));
            JsonObject shown = new JsonObject();
            shown.put("step", steps.selectedIndex() + 1);
            if (changes != null) {
                shown.put("summary", EditDiff.summary(changes));
                JsonArray lines = new JsonArray();
                changes.forEach(e -> lines.add(e.type() + " " + e.text()));
                shown.put("lines", lines);
            } else {
                shown.put("summary", "the step has no output");
            }
            root.put("diff", shown);
        }
        if (pendingChange != null) {
            // what Ctrl+S writes, waiting for Enter (write) or Esc (cancel)
            JsonObject pending = new JsonObject();
            pending.put("file", pendingChange.file().toString());
            pending.put("line", pendingChange.line());
            pending.put("content", pendingChange.after());
            root.put("pendingWrite", pending);
        }
        if (fix != null) {
            // the script the AI fixed, waiting for Enter (confirm) or being typed (live)
            JsonObject pending = new JsonObject();
            pending.put("step", fix.step());
            pending.put("script", fix.script());
            pending.put("typing", replay != null);
            root.put("pendingFix", pending);
        }
        if (run.isRunning()) {
            root.put("running", true);
        } else {
            root.put("elapsed", run.elapsed());
        }
        return root;
    }

    // ---- Rendering ----

    @Override
    public void render(Frame frame, Rect area) {
        takeFix();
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
            renderBefore(frame, cols.get(0));
            renderScript(frame, cols.get(1));
            renderAfter(frame, cols.get(2));
        } else {
            int lines = steps.selected().script().lineCount();
            int scriptHeight = focus == Pane.SCRIPT
                    ? Math.min(Math.max(3, lines + 2), Math.max(3, body.height() / 2))
                    : 3;
            List<Rect> parts = Layout.vertical()
                    .constraints(Constraint.length(scriptHeight), Constraint.fill())
                    .split(body);
            renderScript(frame, parts.get(0));
            List<Rect> cols = Layout.horizontal()
                    .constraints(focus == Pane.BEFORE ? Constraint.fill(3) : Constraint.fill(2),
                            focus == Pane.AFTER ? Constraint.fill(3) : Constraint.fill(2))
                    .split(parts.get(1));
            renderBefore(frame, cols.get(0));
            renderAfter(frame, cols.get(1));
        }
        if (fileBrowser.isVisible()) {
            fileBrowser.render(frame, area);
        }
        diffPopup.render(frame, area);
    }

    /** The pane with the focus gets the most room: mostly the script, with its output live beside it. */
    private Constraint[] paneWeights() {
        return switch (focus) {
            case BEFORE -> new Constraint[] { Constraint.fill(5), Constraint.fill(4), Constraint.fill(4) };
            case SCRIPT -> new Constraint[] { Constraint.fill(3), Constraint.fill(5), Constraint.fill(4) };
            case AFTER -> new Constraint[] { Constraint.fill(3), Constraint.fill(4), Constraint.fill(6) };
        };
    }

    /** The chain on one line: the sample, then each step with how it went, the selected one in brackets. */
    private void renderBreadcrumb(Frame frame, Rect area) {
        List<Span> spans = new ArrayList<>();
        spans.add(Span.styled(" sample ", Theme.muted()));
        spans.add(Span.raw(sampleSource != null ? sampleSource : sample.text().isBlank() ? "(none)" : "typed"));
        String extras = message != null ? message.extras() : "";
        if (!extras.isEmpty()) {
            spans.add(Span.styled(" (" + extras + ")", Theme.muted()));
        }
        for (int i = 0; i < steps.size(); i++) {
            spans.add(Span.styled(" › ", Theme.muted()));
            String label = steps.get(i).step().label();
            if (i == steps.selectedIndex()) {
                spans.add(Span.styled("[" + label + "]", Style.EMPTY.fg(Theme.accent()).bold()));
            } else {
                spans.add(Span.raw(label));
            }
            JsonObject answer = run.answer(i);
            if (answer != null) {
                boolean ok = "ok".equals(answer.getString("status"));
                spans.add(Span.styled(ok ? " ✓" : " ✗", ok ? Theme.success() : Theme.error()));
            }
        }
        spans.add(Span.styled("  ·  in ", Theme.muted()));
        spans.add(Span.raw(whereLabel()));
        if (notice != null) {
            spans.add(Span.styled("   " + notice, Theme.error()));
        }
        frame.renderWidget(Paragraph.from(Line.from(spans)), area);
    }

    /** Where the steps run: the selected integration, or a local scratch context when none is selected. */
    private String whereLabel() {
        IntegrationInfo info = ctx.findSelectedIntegration();
        if (info != null && TransformRun.pidOf(ctx.selectedPid) != null) {
            return info.name != null ? info.name : "pid " + ctx.selectedPid;
        }
        return "a local scratch context";
    }

    private void renderBefore(Frame frame, Rect area) {
        int index = steps.selectedIndex();
        if (index == 0) {
            // the breadcrumb says where a message came from, and what goes with its body: the title is narrow
            String title = message != null ? " Before · message "
                    : sampleSource != null ? " Before · " + sampleSource + " " : " Before · sample ";
            renderEditor(frame, area, sample, Pane.BEFORE, title,
                    "Type or paste a sample message, or Ctrl+F to load a file");
            return;
        }
        // the input of a later step: the output of the step before, as that step gave it
        String input = run.input(index);
        List<Line> lines = new ArrayList<>();
        if (input != null) {
            for (String line : TransformRun.output(input).split("\n", -1)) {
                lines.add(Line.from(line));
            }
        } else if (run.answer(index - 1) == null && run.input(index - 1) == null) {
            lines.add(Line.from(Span.styled("Step " + index + " did not run", Theme.muted())));
        } else {
            JsonObject answer = run.answer(index - 1);
            boolean failed = answer != null && !"ok".equals(answer.getString("status"));
            lines.add(Line.from(Span.styled(failed ? "Step " + index + " failed: see its After" : "(empty)",
                    Theme.muted())));
        }
        // the breadcrumb names the step: the title is short, as the Before pane is narrow while the script has the focus
        beforeScroll = renderText(frame, area, " Before · from step " + index + " ", Pane.BEFORE, lines, beforeScroll);
    }

    private void renderScript(Frame frame, Rect area) {
        TransformSteps.Edit step = steps.selected();
        String title = " Step " + (steps.selectedIndex() + 1) + " of " + steps.size() + " · " + step.kind() + " ";
        renderEditor(frame, area, step.script(), Pane.SCRIPT, title, TransformRun.placeholder(step.kind()));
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
        int index = steps.selectedIndex();
        List<EditDiff.DiffEntry> changes = diff ? TransformDiff.of(run.input(index), run.answer(index)) : null;
        if (changes != null && !run.isRunning()) {
            Block block = Block.builder()
                    .title(Title.from(" After · diff with Before " + EditDiff.summary(changes) + " "))
                    .borders(Borders.ALL)
                    .borderType(BorderType.ROUNDED)
                    .borderStyle(ctx.paneBorder(focus == Pane.AFTER && !fileBrowser.isVisible()))
                    .build();
            frame.renderWidget(block, area);
            afterScroll = EditDiff.render(frame, block.inner(area), changes, afterScroll);
            return;
        }
        int failed = failedBefore(index);
        List<Line> lines = new ArrayList<>(
                failed >= 0 && run.answer(index) == null
                        ? List.of(Line.from(Span.styled("Not run: step " + (failed + 1) + " failed", Theme.muted())))
                        : TransformRun.afterLines(run.answer(index), steps.selected().script().text().isBlank()));
        String asText = message != null && index == 0
                ? TransformRun.Sample.dataAsText(message.bodyType(), sample.text()) : null;
        if (asText != null) {
            // a Map or List body of History or Errors is its toString: say so before the output that fails on it
            lines.add(0, Line.from(Span.styled("note: " + asText, Theme.warning())));
            lines.add(1, Line.from(""));
        }
        afterScroll = renderText(frame, area, afterTitle(), Pane.AFTER, lines, afterScroll);
    }

    /** The first step before the given one that failed, which stopped the steps after it; -1 for none. */
    private int failedBefore(int index) {
        for (int i = 0; i < index; i++) {
            JsonObject answer = run.answer(i);
            if (answer != null && !"ok".equals(answer.getString("status"))) {
                return i;
            }
        }
        return -1;
    }

    /** Draws read-only text in a pane; returns the scroll offset, kept within the text. */
    private int renderText(Frame frame, Rect area, String title, Pane pane, List<Line> lines, int scroll) {
        boolean focused = focus == pane && !fileBrowser.isVisible();
        Block block = Block.builder()
                .title(Title.from(title))
                .borders(Borders.ALL)
                .borderType(BorderType.ROUNDED)
                .borderStyle(ctx.paneBorder(focused))
                .build();
        int offset = Math.min(scroll, Math.max(0, lines.size() - 1));
        frame.renderWidget(Paragraph.builder()
                .text(Text.from(lines))
                .overflow(Overflow.WRAP_WORD)
                .scroll(offset)
                .block(block)
                .build(), area);
        return offset;
    }

    private String afterTitle() {
        if (run.isRunning()) {
            return " After · running… ";
        }
        JsonObject answer = run.answer(steps.selectedIndex());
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
        if (replay != null) {
            hint(spans, "Esc", "cancel the AI's fix");
            return;
        }
        if (diffPopup.isVisible()) {
            diffPopup.renderFooter(spans);
            return;
        }
        hint(spans, "Tab", "pane");
        hint(spans, "F5", "run");
        hint(spans, "F7", diff ? "output" : "diff");
        if (message != null && message.place() != null) {
            hint(spans, "Ctrl+S", "write to route");
        }
        if (ctx.askAiCallback != null) {
            hint(spans, "Shift+F8", "fix with AI");
        }
        if (steps.size() > 1) {
            hint(spans, TuiIcons.HINT_CTRL_H, "step");
        }
        hint(spans, TuiIcons.HINT_CTRL_V, "kind");
        hint(spans, "Ctrl+N", "add step");
        if (steps.size() > 1) {
            hint(spans, "Ctrl+D", "remove step");
        }
        hint(spans, "Ctrl+F", "sample file");
        if (focus == Pane.AFTER || focus == Pane.BEFORE && steps.selectedIndex() > 0) {
            hint(spans, TuiIcons.HINT_SCROLL, "scroll");
        }
    }
}
