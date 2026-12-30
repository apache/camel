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
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.tamboui.layout.Rect;
import dev.tamboui.style.Overflow;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import dev.tamboui.text.Text;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.MouseEvent;
import dev.tamboui.widgets.Clear;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.block.BorderType;
import dev.tamboui.widgets.block.Borders;
import dev.tamboui.widgets.input.TextInputState;
import dev.tamboui.widgets.paragraph.Paragraph;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay;
import org.apache.camel.dsl.jbang.core.common.CliException;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hint;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hintLast;

/**
 * The form of a replay (CAMEL-29031): the folder with the recorded messages, the route to send them to, how long the
 * stubs wait, and what to ignore. It says how many messages the folder has while it is typed.
 */
final class ReplayForm {

    private static final int FOLDER = 0;
    private static final int ROUTE = 1;
    private static final int DELAY = 2;
    private static final int IGNORE = 3;
    private static final int FIELDS = 4;
    private static final int LABEL_WIDTH = 9;
    private static final int HEIGHT = 13;
    private static final String RECORDINGS = "recordings";

    private static final String[] DESCRIPTIONS = {
            "The folder that camel trace --save --with-reply recorded the messages to",
            "The route to send the messages to",
            "How long a stub waits before it answers: recorded (as the real system did), none, or a factor such as 0.5",
            "What is different each time, separated by comma: /createdAt, /items/*/id, header:orderTime, or calls" };

    private final FolderBrowser browser = new FolderBrowser();
    // the folder used last for an integration
    private final Map<String, String> lastFolders = new HashMap<>();

    private boolean visible;
    private String pid;
    private String name;
    private Path directory;
    private List<String> routes = List.of();
    private int route;
    private TextInputState folder = new TextInputState("");
    private TextInputState delay = new TextInputState("");
    private TextInputState ignore = new TextInputState("");
    private int focus;
    // what the folder has, for the text it was read for
    private String readFolder;
    private int messages;
    private String problem;

    boolean isVisible() {
        return visible;
    }

    void close() {
        visible = false;
        browser.close();
    }

    /**
     * Opens the form for an integration.
     *
     * @param routeId the route to select, or null
     */
    void open(IntegrationInfo info, String routeId) {
        start(info);
        String last = lastFolders.get(info.name);
        folder = field(last != null ? last : guessFolder(directory, routes, routeId));
        route = Math.max(0, routes.indexOf(routeId != null ? routeId : routeOf(folder.text())));
        delay = field("recorded");
        ignore = field("");
    }

    /** Opens the form with what was replayed, to change it. */
    void open(IntegrationInfo info, MessageReplays.Request request) {
        start(info);
        folder = field(request.folder().toString());
        route = Math.max(0, routes.indexOf(request.route()));
        delay = field(request.delay());
        ignore = field(String.join(",", request.ignore()));
        focus = IGNORE;
    }

    private void start(IntegrationInfo info) {
        pid = info.pid;
        name = info.name;
        directory = Path.of(info.directory != null && !info.directory.isBlank()
                ? info.directory : System.getProperty("user.dir"));
        routes = info.routes.stream().map(r -> r.routeId).toList();
        focus = FOLDER;
        readFolder = null;
        problem = null;
        visible = true;
        browser.setOnSelect(path -> folder = field(path));
    }

    private static TextInputState field(String text) {
        TextInputState state = new TextInputState(text);
        state.moveCursorToEnd();
        return state;
    }

    /** The route that the messages were recorded of, when the folder is named after it. */
    private String routeOf(String text) {
        Path path = path(text);
        return path != null && path.getFileName() != null ? path.getFileName().toString() : null;
    }

    /** The folder with a recording in the folder of the integration: recordings, or recordings/orders of a route. */
    static String guessFolder(Path directory, List<String> routes, String routeId) {
        Path recordings = directory.resolve(RECORDINGS);
        List<Path> candidates = new ArrayList<>();
        try {
            if (routeId != null) {
                candidates.add(recordings.resolve(routeId));
            }
            candidates.add(recordings);
            routes.forEach(r -> candidates.add(recordings.resolve(r)));
        } catch (InvalidPathException e) {
            // a route whose id is no file name
        }
        for (Path candidate : candidates) {
            try {
                if (MessageReplay.count(candidate) > 0) {
                    return directory.relativize(candidate).toString();
                }
            } catch (CliException | IOException e) {
                // no recording: the next one
            }
        }
        return RECORDINGS;
    }

    /** The folder of the text: a relative one is in the folder of the integration. */
    private Path path(String text) {
        String s = text.strip();
        if (s.isEmpty()) {
            return null;
        }
        if (s.equals("~") || s.startsWith("~/")) {
            s = System.getProperty("user.home") + s.substring(1);
        }
        try {
            return directory.resolve(s).normalize();
        } catch (InvalidPathException e) {
            return null;
        }
    }

    /** Looks what the folder has, when its text has changed. */
    private void readFolder() {
        String text = folder.text();
        if (text.equals(readFolder)) {
            return;
        }
        readFolder = text;
        messages = 0;
        problem = null;
        Path path = path(text);
        try {
            if (path == null) {
                problem = "Which folder has the recorded messages?";
            } else {
                messages = MessageReplay.count(path);
            }
        } catch (CliException | IOException e) {
            problem = e.getMessage();
        }
    }

    /**
     * Handles a key.
     *
     * @return what to replay when Enter starts it, else null
     */
    MessageReplays.Request handleKeyEvent(KeyEvent ke) {
        if (browser.isVisible()) {
            browser.handleKeyEvent(ke);
            return null;
        }
        if (ke.isCancel()) {
            visible = false;
        } else if (ke.isConfirm() || ke.isKey(KeyCode.F5)) {
            return confirm();
        } else if (ke.hasCtrl() && ke.isChar('f')) {
            Path path = path(folder.text());
            browser.open((path != null && path.toFile().isDirectory() ? path : directory).toString());
        } else if (ke.isUp()) {
            focus = Math.floorMod(focus - 1, FIELDS);
        } else if (ke.isDown() || ke.isKey(KeyCode.TAB)) {
            focus = (focus + 1) % FIELDS;
        } else if (focus == ROUTE) {
            pickRoute(ke);
        } else {
            FormHelper.handleTextInput(ke, text(focus));
            problem = focus == FOLDER ? problem : null;
            readFolder = focus == FOLDER ? readFolder : null;
        }
        return null;
    }

    private void pickRoute(KeyEvent ke) {
        if (routes.isEmpty()) {
            return;
        }
        String typed = FormHelper.typedText(ke);
        if (ke.isLeft() || ke.isRight()) {
            route = Math.floorMod(route + (ke.isRight() ? 1 : -1), routes.size());
        } else if (typed != null) {
            // the next route that starts with the letter
            for (int i = 1; i <= routes.size(); i++) {
                int next = (route + i) % routes.size();
                if (routes.get(next).toLowerCase(Locale.ROOT).startsWith(typed.toLowerCase(Locale.ROOT))) {
                    route = next;
                    return;
                }
            }
        }
    }

    private MessageReplays.Request confirm() {
        readFolder = null;
        readFolder();
        if (problem != null || routes.isEmpty()) {
            focus = FOLDER;
            return null;
        }
        MessageReplays.Request request = new MessageReplays.Request(
                pid, name, routes.get(route), path(folder.text()), delay.text().strip(),
                MessageReplay.ignore(ignore.text()));
        try {
            // checks the options
            new MessageReplay(request.options());
        } catch (CliException e) {
            problem = e.getMessage().replaceFirst("^--", "");
            return null;
        }
        lastFolders.put(name, folder.text().strip());
        visible = false;
        return request;
    }

    /** How many messages the folder of the form has. */
    int messages() {
        return messages;
    }

    void handlePaste(String text) {
        if (!browser.isVisible() && focus != ROUTE) {
            FormHelper.handlePaste(text, text(focus));
        }
    }

    boolean handleMouseEvent(MouseEvent me) {
        return browser.isVisible() && browser.handleMouseEvent(me);
    }

    private TextInputState text(int field) {
        return switch (field) {
            case FOLDER -> folder;
            case DELAY -> delay;
            default -> ignore;
        };
    }

    void render(Frame frame, Rect area) {
        if (browser.isVisible()) {
            browser.render(frame, area);
            return;
        }
        Rect popup = DialogHelper.centered(area, DialogHelper.clampWidth(area, 50, 110), HEIGHT);
        frame.renderWidget(Clear.INSTANCE, popup);
        Block block = Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL)
                .title(" Replay recorded messages to " + name + " ").build();
        frame.renderWidget(block, popup);
        Rect inner = block.inner(popup);
        int x = inner.left() + 1;
        int width = Math.max(1, inner.width() - 2);
        int fieldWidth = Math.max(1, width - LABEL_WIDTH);
        int y = inner.top() + 1;
        for (int i = 0; i < FIELDS; i++, y++) {
            boolean selected = i == focus;
            FormHelper.renderLabel(frame, x, y, LABEL_WIDTH, label(i), selected);
            Rect at = new Rect(x + LABEL_WIDTH, y, fieldWidth, 1);
            if (i == ROUTE) {
                renderRoute(frame, at, selected);
            } else {
                FormHelper.renderTextField(frame, at, text(i), selected, i == IGNORE ? "(nothing)" : null);
            }
        }
        readFolder();
        y++;
        List<Line> lines = new ArrayList<>();
        lines.add(Line.from(Span.styled(DESCRIPTIONS[focus], Theme.muted())));
        lines.add(Line.from(problem != null
                ? Span.styled(problem, Theme.warning())
                : Span.styled(messages == 1 ? "1 recorded message" : messages + " recorded messages", Theme.success())));
        frame.renderWidget(Paragraph.builder().overflow(Overflow.WRAP_WORD).text(Text.from(lines)).build(),
                new Rect(x, y, width, Math.max(1, inner.bottom() - y)));
    }

    private void renderRoute(Frame frame, Rect at, boolean selected) {
        String text = routes.isEmpty() ? "(no routes)" : routes.get(route);
        List<Span> spans = new ArrayList<>();
        spans.add(Span.styled(text, selected ? Theme.selectionBg() : Style.EMPTY));
        if (routes.size() > 1) {
            spans.add(Span.styled("  ◂ ▸ " + (route + 1) + " of " + routes.size(), Theme.muted()));
        }
        frame.renderWidget(Paragraph.from(Line.from(spans)), at);
    }

    private static String label(int field) {
        return switch (field) {
            case FOLDER -> "Folder";
            case ROUTE -> "Route";
            case DELAY -> "Delay";
            default -> "Ignore";
        };
    }

    void renderFooter(List<Span> spans) {
        if (browser.isVisible()) {
            browser.renderFooter(spans);
            return;
        }
        hint(spans, "↑↓", "field");
        if (focus == ROUTE) {
            hint(spans, "←→", "pick");
        }
        hint(spans, "Ctrl+F", "browse");
        hint(spans, "Enter", "replay");
        hintLast(spans, "Esc", "cancel");
    }
}
