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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import dev.tamboui.layout.Rect;
import dev.tamboui.style.Overflow;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import dev.tamboui.text.Text;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.widgets.Clear;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.block.BorderType;
import dev.tamboui.widgets.block.Borders;
import dev.tamboui.widgets.input.TextInputState;
import dev.tamboui.widgets.paragraph.Paragraph;
import org.apache.camel.dsl.jbang.core.commands.action.MessageRecording;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hint;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hintLast;

/**
 * The form of a recording (CAMEL-29035): the route whose messages to record, the folder to write them to, how many, and
 * whether to hide the values of sensitive headers. The folder is a new one, named after the route.
 */
final class RecordForm {

    private static final int ROUTE = 0;
    private static final int FOLDER = 1;
    private static final int COUNT = 2;
    private static final int MASK = 3;
    private static final int FIELDS = 4;
    private static final int LABEL_WIDTH = 10;
    private static final int HEIGHT = 14;
    private static final String DEFAULT_COUNT = "20";

    private static final String[] LABELS = { "Route", "Folder", "Messages", "Mask" };
    private static final String[] DESCRIPTIONS = {
            "The route whose messages to record, with its answers and its calls to external systems",
            "A folder without messages: one per recording",
            "The recording ends when it has that many, or when you press r again",
            "Hides the values of sensitive headers, such as Authorization, but not the data in a body" };

    private boolean visible;
    private String pid;
    private String name;
    private Path directory;
    private List<String> routes = List.of();
    private int route;
    private TextInputState folder = new TextInputState("");
    // the folder is the one the form came up with, so it follows the route
    private boolean folderFollows;
    private TextInputState count = new TextInputState("");
    private boolean mask;
    private int focus;
    private String problem;

    boolean isVisible() {
        return visible;
    }

    void close() {
        visible = false;
    }

    /**
     * Opens the form for an integration.
     *
     * @param routeId the route to select, or null
     */
    void open(IntegrationInfo info, String routeId) {
        pid = info.pid;
        name = info.name;
        directory = FormHelper.directory(info);
        routes = info.routes.stream().map(r -> r.routeId).toList();
        route = Math.max(0, routes.indexOf(routeId));
        folderFollows = true;
        folderOfRoute();
        count = FormHelper.field(DEFAULT_COUNT);
        focus = ROUTE;
        problem = null;
        visible = true;
    }

    private void folderOfRoute() {
        if (folderFollows && !routes.isEmpty()) {
            folder = FormHelper.field(newFolder(directory, routes.get(route)));
        }
    }

    /** A folder named after the route that has no messages yet: recordings/orders, else recordings/orders-2. */
    static String newFolder(Path directory, String route) {
        String base = ReplayForm.RECORDINGS + "/" + route.replaceAll("[^\\w.-]", "-");
        String answer = base;
        for (int i = 2; i <= MessageRecording.MAX_COUNT && hasMessages(directory.resolve(answer)); i++) {
            answer = base + "-" + i;
        }
        return answer;
    }

    private static boolean hasMessages(Path folder) {
        try {
            return MessageRecording.hasMessages(folder);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Handles a key.
     *
     * @return what to record when Enter starts it, else null
     */
    MessageRecordings.Request handleKeyEvent(KeyEvent ke) {
        if (ke.isCancel()) {
            visible = false;
        } else if (ke.isConfirm() || ke.isKey(KeyCode.F5)) {
            return confirm();
        } else if (ke.isUp()) {
            focus = Math.floorMod(focus - 1, FIELDS);
        } else if (ke.isDown() || ke.isKey(KeyCode.TAB)) {
            focus = (focus + 1) % FIELDS;
        } else if (focus == ROUTE) {
            route = FormHelper.pick(ke, routes, route);
            folderOfRoute();
            problem = null;
        } else if (focus == MASK) {
            if (ke.isChar(' ')) {
                mask = !mask;
            }
        } else {
            edit(() -> FormHelper.handleTextInput(ke, text(focus)));
        }
        return null;
    }

    private void edit(Runnable change) {
        String before = folder.text();
        change.run();
        folderFollows &= before.equals(folder.text());
        problem = null;
    }

    void handlePaste(String text) {
        if (focus == FOLDER || focus == COUNT) {
            edit(() -> FormHelper.handlePaste(text, text(focus)));
        }
    }

    private TextInputState text(int field) {
        return field == FOLDER ? folder : count;
    }

    private MessageRecordings.Request confirm() {
        if (routes.isEmpty()) {
            return null;
        }
        Path path = FormHelper.path(directory, folder.text());
        if (path == null) {
            return wrong(FOLDER, "Which folder to write the messages to?");
        }
        try {
            if (MessageRecording.hasMessages(path)) {
                return wrong(FOLDER, "The folder has messages already: choose another one");
            }
        } catch (IOException e) {
            return wrong(FOLDER, e.getMessage());
        }
        int messages = count();
        if (messages < 1) {
            return wrong(COUNT, "A number from 1 to " + MessageRecording.MAX_COUNT);
        }
        visible = false;
        return new MessageRecordings.Request(
                pid, name, routes.get(route), path, folder.text().strip(), messages, mask);
    }

    private MessageRecordings.Request wrong(int field, String text) {
        focus = field;
        problem = text;
        return null;
    }

    private int count() {
        try {
            int n = Integer.parseInt(count.text().strip());
            return n <= MessageRecording.MAX_COUNT ? n : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    void render(Frame frame, Rect area) {
        Rect popup = DialogHelper.centered(area, DialogHelper.clampWidth(area, 50, 110), HEIGHT);
        frame.renderWidget(Clear.INSTANCE, popup);
        Block block = Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL)
                .title(" Record messages of " + name + " for a replay ").build();
        frame.renderWidget(block, popup);
        Rect inner = block.inner(popup);
        int x = inner.left() + 1;
        int width = Math.max(1, inner.width() - 2);
        int y = inner.top() + 1;
        for (int i = 0; i < FIELDS; i++, y++) {
            boolean selected = i == focus;
            FormHelper.renderLabel(frame, x, y, LABEL_WIDTH, LABELS[i], selected);
            Rect at = new Rect(x + LABEL_WIDTH, y, Math.max(1, width - LABEL_WIDTH), 1);
            if (i == ROUTE) {
                FormHelper.renderPick(frame, at, routes, route, selected);
            } else if (i == MASK) {
                frame.renderWidget(Paragraph.from(Line.from(Span.styled(
                        mask ? "[x]" : "[ ]", selected ? Theme.selectionBg() : Style.EMPTY))), at);
            } else {
                FormHelper.renderTextField(frame, at, text(i), selected, null);
            }
        }
        y++;
        List<Line> lines = new ArrayList<>();
        lines.add(Line.from(problem != null
                ? Span.styled(problem, Theme.warning()) : Span.styled(DESCRIPTIONS[focus], Theme.muted())));
        lines.add(Line.from(Span.styled(
                "The messages may hold personal data and secrets: do not commit the folder", Theme.muted())));
        frame.renderWidget(Paragraph.builder().overflow(Overflow.WRAP_WORD).text(Text.from(lines)).build(),
                new Rect(x, y, width, Math.max(1, inner.bottom() - y)));
    }

    void renderFooter(List<Span> spans) {
        hint(spans, "↑↓", "field");
        if (focus == ROUTE) {
            hint(spans, "←→", "pick");
        } else if (focus == MASK) {
            hint(spans, "Space", "toggle");
        }
        hint(spans, "Enter", "record");
        hintLast(spans, "Esc", "cancel");
    }
}
