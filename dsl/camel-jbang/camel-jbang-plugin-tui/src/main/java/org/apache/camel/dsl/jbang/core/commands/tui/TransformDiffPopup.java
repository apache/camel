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

import java.util.List;

import dev.tamboui.layout.Rect;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.widgets.Clear;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.block.BorderType;
import dev.tamboui.widgets.block.Borders;
import dev.tamboui.widgets.block.Title;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hint;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hintLast;

/**
 * Shows a change the Transform tab is about to make as a unified diff (removed lines on red, added lines on green, as
 * the source editor's F7 overlay and the AI's file writes show it), for the user to confirm with Enter or cancel with
 * Esc: the steps Ctrl+S writes into the route file (CAMEL-28613), and the script the AI fixed after Shift+F8
 * (CAMEL-28614). Nothing changes before Enter.
 */
final class TransformDiffPopup {

    private boolean visible;
    private String title = "";
    private String confirmLabel = "apply";
    private List<EditDiff.DiffEntry> entries = List.of();
    private int scrollY;
    private int pageSize = 10;

    boolean isVisible() {
        return visible;
    }

    /**
     * Shows the change from before to after.
     *
     * @param title        what the change is; the size of the diff is added to it
     * @param confirmLabel what Enter does, as the footer says it
     */
    void open(String title, String before, String after, String confirmLabel) {
        this.entries = EditDiff.unifiedDiff(before.lines().toList(), after.lines().toList(), 3);
        this.title = " " + title + "  " + EditDiff.summary(entries) + " ";
        this.confirmLabel = confirmLabel;
        this.scrollY = 0;
        this.visible = true;
    }

    void close() {
        visible = false;
    }

    /**
     * Enter confirms, Esc cancels, the arrows and pages scroll the diff.
     *
     * @return true when Enter confirmed, false when Esc cancelled, null for any other key
     */
    Boolean handleKeyEvent(KeyEvent ke) {
        if (ke.isConfirm()) {
            close();
            return Boolean.TRUE;
        } else if (ke.isCancel()) {
            close();
            return Boolean.FALSE;
        } else if (ke.isUp()) {
            scrollY = Math.max(0, scrollY - 1);
        } else if (ke.isDown()) {
            scrollY++;
        } else if (ke.isPageUp() || ke.isKey(KeyCode.PAGE_UP)) {
            scrollY = Math.max(0, scrollY - pageSize);
        } else if (ke.isPageDown() || ke.isKey(KeyCode.PAGE_DOWN)) {
            scrollY += pageSize;
        }
        return null;
    }

    void render(Frame frame, Rect area) {
        if (!visible) {
            return;
        }
        Style accent = Theme.warning();
        int popupW = Math.max(20, Math.min(area.width() - 4, 120));
        int popupH = Math.max(6, Math.min(area.height() - 2, entries.size() + 2));
        Rect popup = DialogHelper.centered(area, popupW, popupH);
        frame.renderWidget(Clear.INSTANCE, popup);
        Block block = Block.builder()
                .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                .borderStyle(accent)
                .title(Title.from(Line.from(Span.styled(TuiHelper.truncate(title, popupW - 4), accent.bold()))))
                .build();
        frame.renderWidget(block, popup);
        Rect inner = block.inner(popup);
        pageSize = Math.max(1, inner.height() - 1);
        scrollY = EditDiff.render(frame, inner, entries, scrollY);
    }

    void renderFooter(List<Span> spans) {
        hint(spans, "Enter", confirmLabel);
        hint(spans, TuiIcons.HINT_SCROLL, "scroll");
        hintLast(spans, "Esc", "cancel");
    }
}
