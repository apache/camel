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
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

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
import dev.tamboui.tui.event.MouseEvent;
import dev.tamboui.tui.event.MouseEventKind;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.block.BorderType;
import dev.tamboui.widgets.block.Borders;
import dev.tamboui.widgets.block.Title;
import dev.tamboui.widgets.list.ListItem;
import dev.tamboui.widgets.list.ListState;
import dev.tamboui.widgets.list.ListWidget;
import dev.tamboui.widgets.list.ScrollMode;
import dev.tamboui.widgets.paragraph.Paragraph;
import dev.tamboui.widgets.scrollbar.ScrollbarState;
import org.apache.camel.dsl.jbang.assist.CompletionItem;
import org.apache.camel.dsl.jbang.assist.DocEntry;
import org.apache.camel.dsl.jbang.assist.EndpointPathAssist;
import org.apache.camel.dsl.jbang.assist.JavaRouteScanner;
import org.apache.camel.dsl.jbang.assist.ProjectBeans;
import org.apache.camel.dsl.jbang.assist.RouteOutline;
import org.apache.camel.dsl.jbang.assist.ScannedRoute;
import org.apache.camel.dsl.jbang.assist.XmlRouteScanner;
import org.apache.camel.dsl.jbang.core.commands.RouteDslConverter;
import org.apache.camel.dsl.jbang.core.commands.ai.KameletChecks;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Source tab showing a file browser in the top panel and a source code viewer in the bottom panel. Replaces the HTTP
 * tab as primary tab 7.
 */
class SourceTab extends AbstractTab {

    private String lastSeenPid;
    private Path rootDir;
    private Path currentDir;
    private final ListState listState = new ListState();
    private final ScrollbarState listScrollState = new ScrollbarState();
    private List<FilesBrowser.FileEntry> entries = Collections.emptyList();
    private final SourceViewer sourceViewer = new SourceViewer();
    private final SourceRunState.Tracker runState = new SourceRunState.Tracker();
    private boolean focusOnViewer;

    private int leftPanelWidth = -1;
    private final DragSplit hSplit = new DragSplit();
    private Rect leftArea;
    private Rect rightArea;

    private final SourceEditAssist assist = new SourceEditAssist(ctx);
    private final ConsumedEndpoints consumedEndpoints = new ConsumedEndpoints(ctx.backgroundExecutor, r -> {
        if (ctx.runner != null) {
            ctx.runner.runOnRenderThread(r);
        }
    });

    SourceEditAssist editAssist() {
        return assist;
    }

    /**
     * Opens the file in the editor for an AI edit replay: the files list is refreshed, the file loaded and edit mode
     * entered with the focus on the viewer. Returns null when the file cannot be edited (or unsaved edits are open).
     */
    EditReplay.Editor openFileForReplay(Path file) {
        if (sourceViewer.isEditMode() && sourceViewer.isDirty()) {
            if (ctx.notificationCallback != null) {
                ctx.notificationCallback.accept("Save or discard your edits first; the AI edit was not applied", true);
            }
            return null;
        }
        refreshFiles();
        for (int idx = 0; idx < entries.size(); idx++) {
            FilesBrowser.FileEntry entry = entries.get(idx);
            if (!entry.directory() && entry.path().equals(file.toString())) {
                listState.select(idx);
                break;
            }
        }
        configureEditAssist(file);
        sourceViewer.loadFile(file);
        if (hasJumpLinks(file)) {
            sourceViewer.setJumpLinks(computeJumpLinks(file));
        }
        if (!sourceViewer.isEditable()) {
            return null;
        }
        sourceViewer.enterEditMode();
        focusOnViewer = true;
        return sourceViewer.replayEditor();
    }

    boolean isViewerEditing() {
        return sourceViewer.isEditMode();
    }

    /** Whether a dialog over the editor has the keys (discard, the problems of a save, the diff, refactor). */
    boolean showsViewerDialog() {
        return sourceViewer.showsDialog();
    }

    /** Steps whose uri: lines are destinations; for switch those of its cases and fallback. */
    private static final Set<String> LINKABLE_KEYWORDS = Set.of(
            "to", "toD", "wireTap", "enrich", "pollEnrich", "deadLetterChannel", "switch");

    record RouteEntry(String routeId, String fromUri, String filePath, int fromLine) {
    }

    /** A send of a route; how is how it reaches the route it sends to, see {@link SendHow#of}. */
    record ToEntry(String routeId, String toUri, String filePath, int toLine, String how) {
    }

    private List<RouteEntry> routeIndex = Collections.emptyList();
    private ProjectBeans projectBeans = ProjectBeans.NONE;
    private long projectBeansStamp;
    private long projectBeansChecked;
    private List<ToEntry> toIndex = Collections.emptyList();
    final GotoRoutePopup gotoRoutePopup = new GotoRoutePopup();
    final GotoSourceNodePopup gotoSourceNodePopup = new GotoSourceNodePopup();
    private final FileActionsPopup fileActionsPopup = new FileActionsPopup();

    SourceTab(MonitorContext ctx) {
        super(ctx);
        // while a tape drives the monitor nothing asks: a file is deleted or converted at once
        fileActionsPopup.setUnattended(() -> ctx.tapeDriven.getAsBoolean());
        sourceViewer.setNotificationCallback((msg, error) -> {
            if (ctx.notificationCallback != null) {
                ctx.notificationCallback.accept(msg, error);
            }
        });
        sourceViewer.setOnFileCreated(this::refreshFiles);
        // the live run data of the selected integration at the end of the lines of its source, and the body types of
        // its steps; dimmed and left out while it runs another version of the file (CAMEL-25897)
        sourceViewer.liveColumn().setLiveRunData(path -> {
            IntegrationInfo info = ctx.findSelectedIntegration();
            return info != null ? LiveRunLines.of(info.routes, path) : Map.of();
        });
        sourceViewer.liveColumn().setStale(runState::stale);
        // the exception of the last failure on a line, for fix with AI (Shift+F8) on a line that fails at runtime
        sourceViewer.liveColumn().setLineFailures((path, line) -> {
            IntegrationInfo info = ctx.findSelectedIntegration();
            return info != null
                    ? RuntimeFailures.lastFailure(info.routes, RuntimeFailures.load(info.pid, ctx::getErrorFile), path, line)
                    : null;
        });
        sourceViewer.setOnFileLoaded(p -> {
            if (hasJumpLinks(p)) {
                sourceViewer.setJumpLinks(computeJumpLinks(p));
            }
        });
        sourceViewer.setValidateOnSave(ctx.validateOnSave);
        sourceViewer.setOnJumpLink(this::handleJumpLink);
    }

    boolean isSourceViewerEditMode() {
        return sourceViewer.isEditMode();
    }

    @Override
    public boolean isTextInputActive() {
        // also treat the file-actions menu and the go-to popups as active input so global single-key shortcuts
        // (q, ?, digits switching tabs, ...) do not fire while the menu, a prompt or a filter is open
        return sourceViewer.isTextInputActive() || fileActionsPopup.isVisible() || isGotoPopupVisible();
    }

    @Override
    public boolean isConfirming() {
        return sourceViewer.isDiscardPending() || fileActionsPopup.isConfirming();
    }

    @Override
    public boolean handlePaste(String text) {
        if (!isTextInputActive()) {
            return false;
        }
        sourceViewer.handlePaste(text);
        return true;
    }

    // ---- MonitorTab ----

    @Override
    public void onTabSelected() {
        if (ctx.selectedPid != null && !ctx.selectedPid.equals(lastSeenPid)) {
            lastSeenPid = ctx.selectedPid;
            onIntegrationChanged();
        } else {
            lastSeenPid = ctx.selectedPid;
            refreshFiles();
        }
        // the run state of the file shown, now rather than at the next refresh, which shows the previous one till then
        ctx.backgroundExecutor.execute(() -> runState.refresh(ctx.findSelectedIntegration()));
    }

    @Override
    public void refreshWhileVisible() {
        runState.refresh(ctx.findSelectedIntegration());
    }

    @Override
    public void onIntegrationChanged() {
        runState.reset();
        lastSeenPid = ctx.selectedPid;
        rootDir = null;
        assist.setRootDir(null);
        currentDir = null;
        entries = Collections.emptyList();
        sourceViewer.reset();
        focusOnViewer = false;
        leftPanelWidth = -1;
        assist.reset();
        routeIndex = Collections.emptyList();
        toIndex = Collections.emptyList();
        refreshFiles();
    }

    @Override
    public boolean handleKeyEvent(KeyEvent ke) {
        if (fileActionsPopup.isVisible()) {
            fileActionsPopup.handleKeyEvent(ke);
            FileActionsPopup.Request req = fileActionsPopup.consumeResult();
            if (req != null) {
                executeFileAction(req);
            }
            return true;
        }

        if (gotoRoutePopup.isVisible()) {
            gotoRoutePopup.handleKeyEvent(ke);
            GotoRoutePopup.RouteItem sel = gotoRoutePopup.consumeSelection();
            if (sel != null) {
                openFileAt(sel.filePath(), sel.fromLine());
            }
            return true;
        }

        if (gotoSourceNodePopup.isVisible()) {
            gotoSourceNodePopup.handleKeyEvent(ke);
            int gotoLine = gotoSourceNodePopup.consumeGotoLineNumber();
            if (gotoLine > 0) {
                sourceViewer.goToLine(gotoLine - 1);
                return true;
            }
            RouteOutline.NodeEntry sel = gotoSourceNodePopup.consumeSelection();
            if (sel != null) {
                openFileAt(sel.filePath(), sel.lineIndex());
            }
            return true;
        }

        if (ke.hasCtrl() && ke.isCharIgnoreCase('g')) {
            gotoSourceNodePopup.open(buildSourceNodeIndex(), sourceViewer.getLineCount());
            return true;
        }

        // the route tree beside the source, wherever the focus is, as Ctrl+G
        if (ke.hasCtrl() && ke.isCharIgnoreCase('t') && sourceViewer.isVisible()) {
            sourceViewer.setRouteTreeShown(!sourceViewer.isRouteTreeShown());
            return true;
        }

        if (sourceViewer.isEditMode() && sourceViewer.isVisible()) {
            return sourceViewer.handleKeyEvent(ke);
        }

        if (ke.isKey(KeyCode.TAB)) {
            if (sourceViewer.isVisible()) {
                focusOnViewer = !focusOnViewer;
            }
            return true;
        }

        if (focusOnViewer && sourceViewer.isVisible()) {
            boolean wasVisible = sourceViewer.isVisible();
            if (sourceViewer.handleKeyEvent(ke)) {
                if (wasVisible && !sourceViewer.isVisible()) {
                    focusOnViewer = false;
                }
                return true;
            }
            if (ke.isCancel()) {
                focusOnViewer = false;
                return true;
            }
        }

        if (!routeIndex.isEmpty() && ke.isChar('g')) {
            gotoRoutePopup.open(routeIndex);
            return true;
        }

        if (focusOnViewer && sourceViewer.isVisible() && !sourceViewer.isEditMode() && ke.isChar('u')) {
            openUsages();
            return true;
        }

        if (!focusOnViewer) {
            return handleFileListKey(ke);
        }

        return false;
    }

    @Override
    public boolean handleMouseEvent(MouseEvent me, Rect area) {
        if (hSplit.handleMouse(me, me.x())) {
            if (hSplit.isDragging() && me.kind() == MouseEventKind.DRAG) {
                leftPanelWidth = Math.max(15, Math.min(me.x() - area.x(), area.width() - 20));
            }
            return true;
        }

        if (leftArea != null && leftArea.contains(me.x(), me.y())) {
            focusOnViewer = false;
            if (me.kind() == MouseEventKind.SCROLL_UP) {
                listState.selectPrevious();
                return true;
            }
            if (me.kind() == MouseEventKind.SCROLL_DOWN) {
                listState.selectNext(entries.size());
                return true;
            }
            if (me.isClick()) {
                int innerTop = leftArea.top() + 1;
                int clicked = listState.offset() + (me.y() - innerTop);
                if (clicked >= 0 && clicked < entries.size()) {
                    listState.select(clicked);
                    openSelectedEntry();
                }
                return true;
            }
            return true;
        }

        if (rightArea != null && rightArea.contains(me.x(), me.y())) {
            if (sourceViewer.isVisible()) {
                focusOnViewer = true;
                return sourceViewer.handleMouseEvent(me);
            }
            return true;
        }

        return false;
    }

    /** Whether the go to route or go to line popup is open: it takes typed text, digits too. */
    private boolean isGotoPopupVisible() {
        return gotoRoutePopup.isVisible() || gotoSourceNodePopup.isVisible();
    }

    @Override
    public boolean handleEscape() {
        // Esc is routed here from CamelMonitor before tab key handling — cancel overlays locally
        if (fileActionsPopup.isVisible()) {
            fileActionsPopup.handleKeyEvent(KeyEvent.ofKey(KeyCode.ESCAPE));
            return true;
        }
        if (gotoRoutePopup.isVisible()) {
            gotoRoutePopup.close();
            return true;
        }
        if (gotoSourceNodePopup.isVisible()) {
            gotoSourceNodePopup.close();
            return true;
        }
        if (sourceViewer.cancelEdit()) {
            return true;
        }
        if (sourceViewer.isSearchInputActive()) {
            sourceViewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.ESCAPE));
            return true;
        }
        if (focusOnViewer) {
            focusOnViewer = false;
            return true;
        }
        return false;
    }

    @Override
    public void navigateUp() {
        listState.selectPrevious();
    }

    @Override
    public void navigateDown() {
        listState.selectNext(entries.size());
    }

    @Override
    public void render(Frame frame, Rect area) {
        sourceViewer.setValidateOnSave(ctx.validateOnSave);
        if (ctx.selectedPid == null) {
            lastSeenPid = null;
            renderNoSelection(frame, area);
            return;
        }
        // Detect PID change (e.g. after restart) and refresh stale file references
        if (!ctx.selectedPid.equals(lastSeenPid)) {
            lastSeenPid = ctx.selectedPid;
            onIntegrationChanged();
        }

        if (sourceViewer.isPlainMode() && sourceViewer.isVisible()) {
            leftArea = null;
            rightArea = area;
            renderSourcePanel(frame, area);
            return;
        }

        if (leftPanelWidth < 0) {
            leftPanelWidth = Math.max(25, Math.min(35, area.width() * 25 / 100));
        }
        leftPanelWidth = Math.max(15, Math.min(leftPanelWidth, area.width() - 20));

        List<Rect> chunks = Layout.horizontal()
                .constraints(Constraint.length(leftPanelWidth), Constraint.fill())
                .split(area);

        leftArea = chunks.get(0);
        rightArea = chunks.get(1);

        int infoHeight = 6;
        List<Rect> leftChunks = Layout.vertical()
                .constraints(Constraint.fill(), Constraint.length(infoHeight))
                .split(leftArea);

        renderFileList(frame, leftChunks.get(0));
        renderInfoPanel(frame, leftChunks.get(1));
        hSplit.setBorderPos(rightArea.x());
        renderSourcePanel(frame, rightArea);

        if (gotoRoutePopup.isVisible()) {
            gotoRoutePopup.render(frame, area);
        }
        if (gotoSourceNodePopup.isVisible()) {
            gotoSourceNodePopup.render(frame, area);
        }
        if (fileActionsPopup.isVisible()) {
            fileActionsPopup.render(frame, area);
        }
    }

    @Override
    public void renderFooter(List<Span> spans) {
        if (fileActionsPopup.isVisible()) {
            fileActionsPopup.renderFooter(spans);
            return;
        }
        if (focusOnViewer && sourceViewer.isVisible()) {
            sourceViewer.renderFooter(spans);
            // also after a jump, which moves the focus to the viewer; not while a term is typed into find or
            // highlight, as the footer is then that field with its keys
            if (!sourceViewer.isEditMode() && !sourceViewer.isTextInputActive()) {
                TuiHelper.hint(spans, "Tab", "files");
                if (!routeIndex.isEmpty()) {
                    TuiHelper.hint(spans, "g", "go to route");
                }
                TuiHelper.hint(spans, "Ctrl+G", "go to");
                if (endpointOnSelectedLine() != null) {
                    TuiHelper.hint(spans, "u", "usages");
                }
            }
        } else {
            TuiHelper.hint(spans, "Enter", "open");
            if (currentDir != null && rootDir != null && !currentDir.equals(rootDir)) {
                TuiHelper.hint(spans, "Bksp", "parent");
            }
            if (sourceViewer.isVisible()) {
                TuiHelper.hint(spans, "Tab", "viewer");
            }
            if (!routeIndex.isEmpty()) {
                TuiHelper.hint(spans, "g", "go to route");
            }
            if (sourceViewer.isVisible()) {
                TuiHelper.hint(spans, "Ctrl+G", "go to");
            }
        }
    }

    @Override
    public void renderFKeyHints(List<Span> spans) {
        // Group the F12 file-actions hint with the global F-keys (next to F10) rather than at the tail. Only shown
        // when the file list is focused (not the viewer) and no dialog is open.
        if (!fileActionsPopup.isVisible() && !(focusOnViewer && sourceViewer.isVisible())) {
            TuiHelper.hint(spans, "F12", "file actions");
        }
        if (focusOnViewer && sourceViewer.showsFixWithAiHint()) {
            TuiHelper.hint(spans, "Shift+F8", "fix with AI");
        }
    }

    @Override
    public String description() {
        return "Browse and view source files of the integration";
    }

    @Override
    public String getHelpText() {
        return DocHelper.loadHelpText("source");
    }

    @Override
    public JsonObject getTableDataAsJson() {
        JsonObject json = new JsonObject();
        json.put("currentDir", currentDir != null ? currentDir.toString() : null);

        var filesArray = new JsonArray();
        for (FilesBrowser.FileEntry entry : entries) {
            JsonObject file = new JsonObject();
            file.put("name", entry.name());
            file.put("directory", entry.directory());
            if (!entry.directory()) {
                file.put("size", entry.size());
                file.put("sizeFormatted", FilesBrowser.formatFileSize(entry.size()));
            }
            file.put("path", entry.path());
            filesArray.add(file);
        }
        json.put("files", filesArray);

        Integer sel = listState.selected();
        if (sel != null && sel < entries.size()) {
            FilesBrowser.FileEntry selected = entries.get(sel);
            json.put("selectedFile", selected.name());
            json.put("selectedIndex", sel);
            Path path = Path.of(selected.path());
            json.put("isCamelSource", isCamelSourceFile(path));
            try {
                BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
                if (!selected.directory()) {
                    json.put("fileSize", attrs.size());
                    json.put("fileSizeFormatted", FilesBrowser.formatFileSize(attrs.size()));
                    int dot = selected.name().lastIndexOf('.');
                    if (dot > 0) {
                        json.put("fileType", selected.name().substring(dot + 1));
                    }
                }
                json.put("lastModified", attrs.lastModifiedTime().toInstant()
                        .atZone(ZoneId.systemDefault()).format(DATE_FMT));
            } catch (IOException e) {
                // ignore
            }
        }
        json.put("totalFiles", entries.size());
        json.put("focusOnViewer", focusOnViewer);
        json.put("viewerOpen", sourceViewer.isVisible());
        // whether the integration runs the file open in the editor as it is saved, so an agent can tell its edit runs
        // (computed now: tui_get_table may read this tab while another one is on screen, which it does not refresh)
        runState.refresh(ctx.findSelectedIntegration());
        runState.addTo(json);
        return json;
    }

    // ---- Internals ----

    private void refreshFiles() {
        IntegrationInfo info = ctx.findSelectedIntegration();
        if (info == null) {
            return;
        }
        Path dir = FilesBrowser.resolveSourceDirectory(info);
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        showSourceDirectory(dir);
    }

    /** Shows the source directory of the integration: its files, and the routes of all its folders indexed. */
    void showSourceDirectory(Path dir) {
        if (rootDir == null || !rootDir.equals(dir)) {
            rootDir = dir;
            assist.setRootDir(dir);
            currentDir = dir;
        }
        if (currentDir != null) {
            loadDirectory(currentDir);
        }
    }

    boolean loadDirectory(Path dir) {
        return loadDirectory(dir, null);
    }

    private boolean loadDirectory(Path dir, String selectName) {
        List<FilesBrowser.FileEntry> dirs = new ArrayList<>();
        List<FilesBrowser.FileEntry> files = new ArrayList<>();
        try (var stream = Files.list(dir)) {
            stream.limit(200)
                    .forEach(p -> {
                        String name = p.getFileName().toString();
                        if (Files.isDirectory(p) && !name.startsWith(".")) {
                            dirs.add(new FilesBrowser.FileEntry(TuiIcons.FOLDER, name, -1, p.toString(), true));
                        } else if (Files.isRegularFile(p)) {
                            String emoji = TuiHelper.fileEmoji(p);
                            long size = 0;
                            try {
                                size = Files.size(p);
                            } catch (IOException e) {
                                // ignore
                            }
                            files.add(new FilesBrowser.FileEntry(emoji, name, size, p.toString(), false));
                        }
                    });
        } catch (IOException e) {
            return false;
        }
        dirs.sort(Comparator.comparing(FilesBrowser.FileEntry::name, String.CASE_INSENSITIVE_ORDER));
        files.sort(Comparator.comparing(FilesBrowser.FileEntry::name, String.CASE_INSENSITIVE_ORDER));

        // auto-descend through empty middle folders (no files and exactly one sub folder)
        // when navigating forward (not when restoring position while navigating back)
        if (selectName == null && files.isEmpty() && dirs.size() == 1) {
            return loadDirectory(Path.of(dirs.get(0).path()));
        }

        List<FilesBrowser.FileEntry> found = new ArrayList<>();
        if (!dir.equals(rootDir)) {
            found.add(new FilesBrowser.FileEntry(TuiIcons.FOLDER, "..", -1, dir.getParent().toString(), true));
        }
        found.addAll(dirs);
        found.addAll(files);

        if (found.isEmpty()) {
            return false;
        }
        entries = found;
        int sel = 0;
        if (selectName != null) {
            for (int i = 0; i < found.size(); i++) {
                if (found.get(i).name().equals(selectName)) {
                    sel = i;
                    break;
                }
            }
        }
        listState.select(sel);
        currentDir = dir;
        buildRouteIndex();
        // Recompute jump links for the currently viewed file so forward/reverse links
        // are immediately usable after the route index is rebuilt (e.g. after extraction).
        String viewedPath = sourceViewer.getCurrentFilePath();
        if (viewedPath != null) {
            Path viewedFile = Path.of(viewedPath);
            if (hasJumpLinks(viewedFile)) {
                sourceViewer.setJumpLinks(computeJumpLinks(viewedFile));
            }
        }
        return true;
    }

    private void navigateBack() {
        if (currentDir == null || currentDir.equals(rootDir)) {
            return;
        }
        Path child = currentDir;
        Path parent = currentDir.getParent();
        // skip back through empty middle folders (parent has no files and only this one sub folder),
        // but never above the root directory
        while (parent != null && !parent.equals(rootDir) && parent.getParent() != null
                && isEmptyMiddleFolder(parent)) {
            child = parent;
            parent = parent.getParent();
        }
        loadDirectory(parent, child.getFileName().toString());
    }

    private boolean isEmptyMiddleFolder(Path dir) {
        int dirCount = 0;
        try (var stream = Files.list(dir)) {
            var it = stream.iterator();
            while (it.hasNext()) {
                Path p = it.next();
                String name = p.getFileName().toString();
                if (Files.isDirectory(p)) {
                    if (name.startsWith(".")) {
                        // hidden directories are not shown
                        continue;
                    }
                    dirCount++;
                    if (dirCount > 1) {
                        return false;
                    }
                } else if (Files.isRegularFile(p)) {
                    // has at least one visible file
                    return false;
                }
            }
        } catch (IOException e) {
            return false;
        }
        return dirCount == 1;
    }

    private boolean handleFileListKey(KeyEvent ke) {
        if (ke.isUp()) {
            listState.selectPrevious();
            return true;
        }
        if (ke.isDown()) {
            listState.selectNext(entries.size());
            return true;
        }
        if (ke.isPageUp()) {
            for (int i = 0; i < 20; i++) {
                listState.selectPrevious();
            }
            return true;
        }
        if (ke.isPageDown()) {
            for (int i = 0; i < 20; i++) {
                listState.selectNext(entries.size());
            }
            return true;
        }
        if (ke.isHome()) {
            listState.select(0);
            return true;
        }
        if (ke.isEnd()) {
            listState.select(entries.size() - 1);
            return true;
        }
        if (ke.isDeleteBackward()) {
            navigateBack();
            return true;
        }
        if (ke.isConfirm()) {
            openSelectedEntry();
            return true;
        }
        if (ke.isKey(KeyCode.F4)) {
            openSelectedEntry();
            if (sourceViewer.isVisible() && sourceViewer.isEditable()) {
                sourceViewer.enterEditMode();
            }
            return true;
        }
        if (ke.isKey(KeyCode.F12)) {
            openFileActionsMenu();
            return true;
        }
        return false;
    }

    private void openFileActionsMenu() {
        if (currentDir == null) {
            return;
        }
        FilesBrowser.FileEntry entry = selectedEntry();
        boolean hasTarget = entry != null && !"..".equals(entry.name());
        boolean routeFile = hasTarget && !entry.directory()
                && (isCamelSourceFile(Path.of(entry.path())) || isJavaRouteFile(Path.of(entry.path())));
        fileActionsPopup.open(hasTarget ? entry.name() : null, hasTarget, routeFile);
    }

    private FilesBrowser.FileEntry selectedEntry() {
        Integer sel = listState.selected();
        if (sel != null && sel >= 0 && sel < entries.size()) {
            return entries.get(sel);
        }
        return null;
    }

    private void executeFileAction(FileActionsPopup.Request req) {
        FilesBrowser.FileEntry entry = selectedEntry();
        try {
            switch (req.action()) {
                case NEW_FILE -> {
                    // TODO: a future template wizard will let the user pick a starter route here
                    Path p = SourceFileOps.createFile(currentDir, req.name());
                    if (loadDirectory(currentDir, p.getFileName().toString())) {
                        openSelectedEntry();
                    }
                    notify("Created " + p.getFileName(), false);
                }
                case NEW_FOLDER -> {
                    Path p = SourceFileOps.createFolder(currentDir, req.name());
                    loadDirectory(currentDir, p.getFileName().toString());
                    notify("Created " + p.getFileName() + "/", false);
                }
                case RENAME -> {
                    if (entry == null) {
                        return;
                    }
                    Path p = SourceFileOps.rename(Path.of(entry.path()), req.name());
                    loadDirectory(currentDir, p.getFileName().toString());
                    notify("Renamed to " + p.getFileName(), false);
                }
                case DUPLICATE -> {
                    if (entry == null) {
                        return;
                    }
                    Path p = SourceFileOps.copy(Path.of(entry.path()), req.name());
                    loadDirectory(currentDir, p.getFileName().toString());
                    notify("Duplicated to " + p.getFileName(), false);
                }
                case DELETE -> {
                    if (entry == null) {
                        return;
                    }
                    String name = entry.name();
                    SourceFileOps.delete(Path.of(entry.path()));
                    loadDirectory(currentDir);
                    notify("Deleted " + name, false);
                }
                case COPY_PATH -> {
                    if (entry == null) {
                        return;
                    }
                    TuiHelper.copyToClipboard(entry.path());
                    notify("Copied path to clipboard", false);
                }
                case CONVERT_YAML -> convert(entry, "yaml", FileActionsPopup.REPLACE.equals(req.name()));
                case CONVERT_XML -> convert(entry, "xml", FileActionsPopup.REPLACE.equals(req.name()));
                case CONVERT_JAVA -> convert(entry, "java", FileActionsPopup.REPLACE.equals(req.name()));
            }
        } catch (Exception e) {
            notify(e.getMessage() != null ? e.getMessage() : e.toString(), true);
        }
    }

    private void notify(String msg, boolean error) {
        if (ctx.notificationCallback != null) {
            ctx.notificationCallback.accept(msg, error);
        }
    }

    /**
     * Converts the route file to another DSL without running it (CAMEL-25254), into a new file next to it which opens;
     * what does not carry over is said at the top of the new file. An existing file is not overwritten.
     */
    private void convert(FilesBrowser.FileEntry entry, String format, boolean replace) throws IOException {
        if (entry == null) {
            return;
        }
        RouteDslConverter.Result r = RouteDslConverter.convert(Path.of(entry.path()), format);
        if (!r.converted()) {
            notify(r.refused(), true);
            return;
        }
        Path target = currentDir.resolve(r.fileName());
        if (Files.exists(target)) {
            notify(r.fileName() + " exists already: rename or delete it first", true);
            return;
        }
        Files.writeString(target, RouteDslConverter.withNotes(r.content(), r.notes(), format), StandardCharsets.UTF_8);
        if (replace) {
            // the converted file takes the place of the original, so the routes are not defined twice (CAMEL-25426)
            SourceFileOps.delete(Path.of(entry.path()));
        }
        if (loadDirectory(currentDir, r.fileName())) {
            openSelectedEntry();
        }
        String notes = r.notes().isEmpty() ? "" : ", see the notes at its top";
        if (replace) {
            notify("Replaced " + entry.name() + " with " + r.fileName() + notes, false);
        } else {
            // both stay, so the folder has the same routes twice: the next run fails with duplicate route ids
            notify("Converted to " + r.fileName() + notes + ". " + entry.name()
                   + " defines the same routes: delete or rename one of them before the next run", true);
        }
    }

    private void openSelectedEntry() {
        if (sourceViewer.isEditMode()) {
            return;
        }
        Integer sel = listState.selected();
        if (sel != null && sel < entries.size()) {
            FilesBrowser.FileEntry entry = entries.get(sel);
            if (entry.directory()) {
                if ("..".equals(entry.name())) {
                    navigateBack();
                } else {
                    loadDirectory(Path.of(entry.path()));
                }
            } else {
                Path filePath = Path.of(entry.path());
                configureEditAssist(filePath);
                sourceViewer.loadFile(filePath);
                if (hasJumpLinks(filePath)) {
                    sourceViewer.setJumpLinks(computeJumpLinks(filePath));
                }
                focusOnViewer = true;
            }
        }
    }

    /** The direct: and seda: endpoints the file sends to and no route of the project consumes, as notes. */
    private List<String> consumerNotes(Path filePath, String content) {
        return consumedEndpoints.notes(filePath, rootDir, content, assist.validationCatalog(), assist.javaSources(),
                () -> sourceViewer.recheck(filePath));
    }

    /**
     * Points the viewer's quick-doc, autocomplete, validation and deprecation hooks at the providers matching the file
     * type (Camel YAML, other Camel source, properties, or none).
     */
    private void configureEditAssist(Path filePath) {
        consumedEndpoints.expire();
        if (SourceCitrusEdit.configure(sourceViewer, filePath, rootDir, assist.validationCatalog(), ctx.askAiCallback)) {
            return;
        }
        // the Camel checks of a Java or XML DSL route file (CAMEL-25208); YAML has its own
        boolean routeFile = !SourceEditAssist.isYamlFile(filePath)
                && (isJavaRouteFile(filePath) || isCamelSourceFile(filePath));
        sourceViewer.setRouteValidator(routeFile ? content -> assist.validateRoutes(filePath, content) : null);
        // a direct: or seda: endpoint no route consumes is a note (CAMEL-24955), and what is deprecated (CAMEL-28275); a
        // YAML file sets its notes below
        sourceViewer.setNotes(routeFile
                ? content -> EndpointPathAssist.withDeprecations(assist, filePath, content,
                        consumerNotes(filePath, content))
                : null);
        sourceViewer.setAskAi(ctx.askAiCallback);
        String name = filePath.getFileName().toString();
        SourceCompletion completion = sourceViewer.completion();
        completion.setUriCompletion(!routeFile ? null : name.endsWith(".java") ? "java" : "xml");
        // simple expressions in every route file: YAML, Java and XML (CAMEL-25219)
        completion.setSimpleCompletion(routeFile || isCamelSourceFile(filePath)
                ? (c, lines) -> assist.provideSimpleCompletions(c, lines, this::beanItems) : null);
        boolean xmlRoute = routeFile && name.toLowerCase().endsWith(".xml");
        sourceViewer.setCursorQuickDocProvider(!routeFile && !isCamelSourceFile(filePath) ? null
                : xmlRoute ? (lines, row, col) -> {
                    // the simple function the cursor is on, else the element or attribute (CAMEL-25244)
                    List<DocEntry> simple = assist.provideSimpleQuickDoc(lines, row, col);
                    return !simple.isEmpty() ? simple : assist.provideXmlQuickDoc(lines, row, col);
                }
                : assist::provideSimpleQuickDoc);
        // the route chain of a Java route (CAMEL-25241)
        completion.setJavaCompletion(routeFile && name.endsWith(".java") ? assist::provideJavaCompletions : null);
        // the elements, attributes and values of an XML route (CAMEL-25240)
        completion.setXmlCompletion(routeFile && name.toLowerCase().endsWith(".xml") ? assist::provideXmlCompletions : null);
        completion.setSemanticCompletion(SourceEditAssist.isYamlFile(filePath) ? assist::provideSemanticCompletions : null);
        if (isCamelSourceFile(filePath)) {
            sourceViewer.setDeprecatedLineScanner(null);
            if (SourceEditAssist.isYamlFile(filePath)) {
                // the options of a kamelet: endpoint start with the properties of its Kamelet (CAMEL-25411)
                completion.setAutocompleteProvider(
                        c -> assist.provideYamlKeyCompletions(c, filePath.toAbsolutePath().getParent()));
                completion.setAutocompleteValueProvider(assist::provideYamlValueCompletions);
                sourceViewer.setEndpointValidator(assist::validateYamlEndpoints);
                // in a Kamelet's template, a property written as ${header.tag} is said to be the placeholder {{tag}}
                sourceViewer.setSimpleValidator(content -> KameletChecks.withTemplateHints(
                        name.toLowerCase(Locale.ROOT), content, assist.validateYamlSimple(content)));
                // the shape of a Kamelet file and the kamelet: endpoints of a route (CAMEL-25411)
                sourceViewer.setKameletValidator(content -> SourceEditAssist.validateKamelets(filePath, content));
                // the notes: a Kamelet's unused dependency, a direct: or seda: endpoint no route consumes (CAMEL-24955)
                // and what is deprecated (CAMEL-28275)
                sourceViewer.setNotes(content -> EndpointPathAssist.withDeprecations(assist, filePath, content,
                        SourceEditAssist.isKameletFile(filePath)
                                ? SourceEditAssist.kameletNotes(filePath, content) : consumerNotes(filePath, content)));
                completion.setListItemNodeChecker(assist::isListChildrenNode);
                sourceViewer.setEditQuickDocProvider(withProjectDocs(assist::provideEditQuickDoc));
            } else {
                // XML: the quick doc of the routes read into the model, Tab in the uri attributes (CAMEL-25208)
                completion.setAutocompleteProvider(assist::provideYamlKeyCompletions);
                completion.setAutocompleteValueProvider(assist::provideYamlValueCompletions);
                sourceViewer.setEditQuickDocProvider(
                        withProjectDocs((lines, row) -> assist.provideRouteEditQuickDoc(filePath, lines, row)));
            }
        } else if (routeFile) {
            // Java: the quick doc of the routes read into the model by the Java DSL parser (CAMEL-25208)
            sourceViewer.setDeprecatedLineScanner(null);
            // Tab in the endpoint uri of from, to, toD...: component names, options and values, as YAML uris have
            completion.setAutocompleteProvider(assist::provideYamlKeyCompletions);
            completion.setAutocompleteValueProvider(assist::provideYamlValueCompletions);
            sourceViewer.setEditQuickDocProvider(
                    withProjectDocs((lines, row) -> assist.provideRouteEditQuickDoc(filePath, lines, row)));
        } else if (SourceEditAssist.isPropertiesFile(filePath)) {
            sourceViewer.setDeprecatedLineScanner(assist::scanDeprecatedProperties);
            completion.setAutocompleteProvider(assist::providePropertyCompletions);
            completion.setAutocompleteValueProvider(assist::providePropertyValueCompletions);
            sourceViewer.setPropertiesValidator(assist::validatePropertyLine);
            sourceViewer.setEditQuickDocProvider(withProjectDocs(assist::provideEditPropertyQuickDoc));
        } else {
            sourceViewer.setDeprecatedLineScanner(null);
            completion.setAutocompleteProvider(null);
            sourceViewer.setEditQuickDocProvider(null);
            completion.setAutocompleteValueProvider(null);
        }
    }

    private boolean isCamelSourceFile(Path path) {
        String name = path.getFileName().toString().toLowerCase();
        if (name.endsWith(".camel.yaml") || name.endsWith(".camel.yml")
                || name.endsWith(".kamelet.yaml") || name.endsWith(".kamelet.yml")) {
            return true;
        }
        if (name.endsWith(".yaml") || name.endsWith(".yml")) {
            return TuiHelper.isCamelYaml(path);
        }
        if (name.endsWith(".xml")) {
            return TuiHelper.isCamelXml(path);
        }
        return false;
    }

    /** Whether the file gets route jump links: Camel YAML and XML, and Java sources with a route builder. */
    private boolean hasJumpLinks(Path path) {
        return isCamelSourceFile(path) || isJavaRouteFile(path);
    }

    private static boolean isJavaRouteFile(Path path) {
        String name = path.getFileName().toString();
        if (!name.endsWith(".java")) {
            return false;
        }
        try {
            return JavaRouteScanner.isJavaRoutes(name, Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return false;
        }
    }

    private void renderFileList(Frame frame, Rect area) {
        Style fileBorderStyle = ctx.paneBorder(!focusOnViewer);
        if (entries.isEmpty()) {
            String noFilesMsg = rootDir == null ? "No source directory found" : "No files found";
            frame.renderWidget(
                    Paragraph.builder()
                            .text(Text.from(Line.from(Span.styled("   " + noFilesMsg, Style.EMPTY.dim()))))
                            .block(Block.builder()
                                    .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                                    .borderStyle(fileBorderStyle)
                                    .title(Title.from(Line.from(
                                            Span.styled(" Files ",
                                                    focusOnViewer ? Style.EMPTY.fg(Theme.accent()) : Theme.title()))))
                                    .build())
                            .build(),
                    area);
            return;
        }

        String panelTitle = " Files";
        if (rootDir != null && currentDir != null && !currentDir.equals(rootDir)) {
            panelTitle += ": " + rootDir.relativize(currentDir);
        }
        panelTitle += " ";

        ListItem[] items = new ListItem[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            FilesBrowser.FileEntry entry = entries.get(i);
            String label = " " + entry.emoji() + " " + entry.name();
            if (entry.directory()) {
                boolean dimDir = entry.name().startsWith(".") || "target".equals(entry.name());
                Style dirStyle = dimDir ? Style.EMPTY.fg(Theme.accent()).dim() : Style.EMPTY.fg(Theme.accent());
                items[i] = ListItem.from(Line.from(Span.styled(label, dirStyle)));
            } else {
                items[i] = ListItem.from(Line.from(Span.raw(label)));
            }
        }

        Style titleStyle = focusOnViewer ? Style.EMPTY.fg(Theme.accent()) : Theme.title();
        ListWidget list = ListWidget.builder()
                .items(items)
                .highlightStyle(focusOnViewer ? Theme.selectionBg().dim() : Theme.selectionBg())
                .highlightSymbol("")
                .scrollMode(ScrollMode.AUTO_SCROLL)
                .block(Block.builder()
                        .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                        .borderStyle(fileBorderStyle)
                        .title(Title.from(Line.from(Span.styled(panelTitle, titleStyle))))
                        .build())
                .build();
        frame.renderStatefulWidget(list, area, listState);
        TuiHelper.renderListScrollbar(frame, area, entries.size(), listState.offset(), listScrollState);
    }

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * The file the Info panel describes, the one the focus is on: the open file when the viewer has the focus, else the
     * one under the cursor of the list (the open file can be another one, opened with g or from another tab).
     */
    Path infoPath() {
        String viewed = sourceViewer.isVisible() && focusOnViewer ? sourceViewer.getCurrentFilePath() : null;
        if (viewed != null) {
            return Path.of(viewed);
        }
        Integer sel = listState.selected();
        return sel != null && sel < entries.size() ? Path.of(entries.get(sel).path()) : null;
    }

    private void renderInfoPanel(Frame frame, Rect area) {
        List<Line> lines = new ArrayList<>();
        Path path = infoPath();
        Integer sel = listState.selected();
        boolean directory = path != null && sel != null && sel < entries.size()
                && entries.get(sel).directory() && path.toString().equals(entries.get(sel).path());
        if (path != null) {
            String name = path.getFileName() != null ? path.getFileName().toString() : "";
            try {
                BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
                if (!directory) {
                    lines.add(Line.from(
                            Span.styled(" Size: ", Style.EMPTY.dim()),
                            Span.raw(FilesBrowser.formatFileSize(attrs.size()))));
                }
                String modified = attrs.lastModifiedTime().toInstant()
                        .atZone(ZoneId.systemDefault()).format(DATE_FMT);
                lines.add(Line.from(
                        Span.styled(" Modified: ", Style.EMPTY.dim()),
                        Span.raw(modified)));
                if (!directory) {
                    String ext = "";
                    int dot = name.lastIndexOf('.');
                    if (dot > 0) {
                        ext = name.substring(dot + 1);
                    }
                    if (!ext.isEmpty()) {
                        lines.add(Line.from(
                                Span.styled(" Type: ", Style.EMPTY.dim()),
                                Span.raw(ext)));
                    }
                }
            } catch (IOException e) {
                // ignore
            }
        }

        Style infoBorderStyle = ctx.paneBorder(!focusOnViewer);
        frame.renderWidget(
                Paragraph.builder()
                        .text(Text.from(lines))
                        .block(Block.builder()
                                .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                                .borderStyle(infoBorderStyle)
                                .title(Title.from(Line.from(
                                        Span.styled(" Info ", focusOnViewer ? Style.EMPTY.fg(Theme.accent()) : Theme.title()))))
                                .build())
                        .build(),
                area);
    }

    // the Route Tree setting last given to the editor: it is given again only when it changes, so Ctrl+T holds
    private Boolean routeTreeDefault;

    private void renderSourcePanel(Frame frame, Rect area) {
        if (routeTreeDefault == null || routeTreeDefault != ctx.routeTree) {
            routeTreeDefault = ctx.routeTree;
            sourceViewer.setRouteTreeShown(ctx.routeTree);
        }
        Style sourceTitleStyle = focusOnViewer ? Theme.title() : Style.EMPTY.fg(Theme.accent());
        Style sourceBorderStyle = ctx.paneBorder(focusOnViewer);
        if (sourceViewer.isVisible()) {
            sourceViewer.setTitleStyle(sourceTitleStyle);
            sourceViewer.setBorderStyle(sourceBorderStyle);
            sourceViewer.setFocused(focusOnViewer);
            sourceViewer.render(frame, area);
            // whether the integration runs the file shown as it is saved, in the view and in the editor (CAMEL-25771)
            if (runState.shown(sourceViewer.getCurrentFilePath(), sourceViewer.isDirty())) {
                // another file, or a save: its run state now, rather than at the next refresh
                ctx.backgroundExecutor.execute(() -> runState.refresh(ctx.findSelectedIntegration()));
            }
            runState.render(frame, area);
        } else {
            runState.shown(null, false);
            List<Line> lines = SourceEmptyLines.of(routeIndex, rootDir);

            frame.renderWidget(
                    Paragraph.builder()
                            .text(Text.from(lines))
                            .block(Block.builder()
                                    .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                                    .borderStyle(sourceBorderStyle)
                                    .title(Title.from(Line.from(
                                            Span.styled(" Source ", sourceTitleStyle))))
                                    .build())
                            .build(),
                    area);
        }
    }

    // ---- Route jump links ----

    /** At most this many files are indexed for the jump links, so a large folder does not stall the tab. */
    static final int MAX_INDEXED_FILES = 2000;

    /** Folders that hold no route sources of the project: build output and tooling; src/test is skipped too. */
    private static final Set<String> SKIPPED_FOLDERS = Set.of("target", "build", "out", "bin", "node_modules");

    /** What was indexed of a file, kept while the file is unchanged. */
    private record Indexed(long modified, List<RouteEntry> routes, List<ToEntry> tos) {
    }

    private final Map<Path, Indexed> indexed = new HashMap<>();
    private long indexedJavaStamp;

    private void buildRouteIndex() {
        List<RouteEntry> fromEntries = new ArrayList<>();
        List<ToEntry> toEntries = new ArrayList<>();
        List<Path> files = routeSources();
        // the Java sources of the project, for the constants a route takes from another class
        Map<String, Supplier<String>> javaSources = new LinkedHashMap<>();
        long javaStamp = 0;
        for (Path f : files) {
            if (f.getFileName().toString().endsWith(".java")) {
                javaSources.put(f.toString(), () -> readQuietly(f));
                javaStamp = 31 * javaStamp + modified(f);
            }
        }
        if (javaStamp != indexedJavaStamp) {
            // a Java route may take a constant of any class of the project: read them again
            indexed.keySet().removeIf(f -> f.getFileName().toString().endsWith(".java"));
            indexedJavaStamp = javaStamp;
        }
        indexed.keySet().retainAll(files);
        for (Path path : files) {
            long modified = modified(path);
            Indexed known = indexed.get(path);
            if (known == null || known.modified() != modified) {
                List<RouteEntry> routes = new ArrayList<>();
                List<ToEntry> tos = new ArrayList<>();
                indexFile(path, javaSources, routes, tos);
                known = new Indexed(modified, routes, tos);
                indexed.put(path, known);
            }
            fromEntries.addAll(known.routes());
            toEntries.addAll(known.tos());
        }
        routeIndex = fromEntries;
        toIndex = toEntries;
    }

    private void indexFile(
            Path path, Map<String, Supplier<String>> javaSources, List<RouteEntry> fromEntries, List<ToEntry> toEntries) {
        if (isJavaRouteFile(path)) {
            scanJavaRoutes(path, javaSources, fromEntries, toEntries);
            return;
        }
        if (!isCamelSourceFile(path)) {
            return;
        }
        if (SourceEditAssist.isYamlFile(path)) {
            scanYamlRoutes(path, fromEntries, toEntries);
        } else if (path.getFileName().toString().toLowerCase().endsWith(".xml")) {
            String content = readQuietly(path);
            if (content != null) {
                addRoutes(path, XmlRouteScanner.scan(content), fromEntries, toEntries);
            }
        }
    }

    /**
     * The files whose routes are indexed: the YAML, XML and Java files under the source directory of the integration,
     * not in build output or test folders; the files of the folder shown when there is no source directory.
     */
    List<Path> routeSources() {
        List<Path> answer = new ArrayList<>();
        if (rootDir == null || !Files.isDirectory(rootDir)) {
            for (FilesBrowser.FileEntry entry : entries) {
                if (!entry.directory() && isRouteSourceName(entry.name())) {
                    answer.add(Path.of(entry.path()));
                }
            }
            return answer;
        }
        try {
            Files.walkFileTree(rootDir, Set.of(), 12, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    String name = dir.getFileName() != null ? dir.getFileName().toString() : "";
                    boolean tests = "test".equals(name) && dir.getParent() != null
                            && dir.getParent().getFileName() != null
                            && "src".equals(dir.getParent().getFileName().toString());
                    if (!dir.equals(rootDir) && (name.startsWith(".") || SKIPPED_FOLDERS.contains(name) || tests)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && isRouteSourceName(file.getFileName().toString())) {
                        answer.add(file);
                    }
                    return answer.size() >= MAX_INDEXED_FILES ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // what was found so far
        }
        return answer;
    }

    /** The Java sources among the files by path, for the constants a Java route takes from another class. */
    private static Map<String, Supplier<String>> javaSources(List<Path> files) {
        Map<String, Supplier<String>> answer = new LinkedHashMap<>();
        for (Path f : files) {
            if (f.getFileName().toString().endsWith(".java")) {
                answer.put(f.toString(), () -> readQuietly(f));
            }
        }
        return answer;
    }

    private static boolean isRouteSourceName(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".java") || lower.endsWith(".xml") || lower.endsWith(".yaml") || lower.endsWith(".yml");
    }

    private static long modified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    /** The routes of a Java source, read by the Java DSL parser without compiling or running it. */
    private void scanJavaRoutes(
            Path file, Map<String, Supplier<String>> javaSources, List<RouteEntry> fromEntries, List<ToEntry> toEntries) {
        String content = readQuietly(file);
        if (content != null) {
            addRoutes(file, JavaRouteScanner.scan(content, javaSources, ArchitectureView.catalog()), fromEntries, toEntries);
        }
    }

    /** Adds the routes a scanner read from a file (Java or XML) to the index. */
    private void addRoutes(Path file, List<ScannedRoute> routes, List<RouteEntry> fromEntries, List<ToEntry> toEntries) {
        String filePath = file.toString();
        for (ScannedRoute route : routes) {
            int before = fromEntries.size();
            emitRouteEntry(fromEntries, route.id(), JavaRouteScanner.uri(route.fromUri()), filePath, route.line());
            String routeId = fromEntries.size() > before ? fromEntries.get(before).routeId() : "";
            for (ScannedRoute.To to : route.tos()) {
                String uri = JavaRouteScanner.uri(to.uri());
                String toUri = DiagramSupport.stripQueryParams(uri);
                if (toUri != null && !toUri.isEmpty()) {
                    // the scanners do not say which step sends (a wire tap): the uri decides
                    toEntries.add(new ToEntry(routeId, toUri, filePath, to.line(), SendHow.of(null, uri, false)));
                }
            }
        }
    }

    private static String readQuietly(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /** Shows a file again when the viewer shows it and it is not being edited: a file an AI tool wrote. */
    void reloadIfShowing(Path file) {
        sourceViewer.reloadIfShowing(file);
    }

    private List<RouteOutline.NodeEntry> buildSourceNodeIndex() {
        List<RouteOutline.NodeEntry> nodes = new ArrayList<>();
        Map<String, Supplier<String>> javaSources = null;
        for (FilesBrowser.FileEntry entry : entries) {
            if (entry.directory()) {
                continue;
            }
            Path path = Path.of(entry.path());
            boolean model = isJavaRouteFile(path)
                    || isCamelSourceFile(path) && path.getFileName().toString().toLowerCase().endsWith(".xml");
            String content = model || isCamelSourceFile(path) && SourceEditAssist.isYamlFile(path)
                    ? readQuietly(path) : null;
            if (content != null) {
                if (model && javaSources == null) {
                    javaSources = javaSources(routeSources());
                }
                nodes.addAll(RouteOutline.of(
                        path.toString(), path.getFileName().toString(), content, javaSources, ArchitectureView.catalog()));
            }
        }
        return nodes;
    }

    private void scanYamlRoutes(Path file, List<RouteEntry> fromEntries, List<ToEntry> toEntries) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return;
        }

        String filePath = file.toString();
        // the template of a Kamelet is the route of kamelet:<its name>, named after it (CAMEL-25411)
        String kamelet = SourceEditAssist.isKameletFile(file) ? kameletName(lines) : null;
        String currentRouteId = null;
        int routeIdIndent = -1;
        int pendingFromLine = -1;
        boolean inLinkableBlock = false;
        int linkableBlockIndent = -1;
        String blockKeyword = null;
        int blockStart = -1;

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }

            int indent = lineIndent(line);

            // reset linkable context when dedented
            if (linkableBlockIndent >= 0 && indent <= linkableBlockIndent) {
                inLinkableBlock = false;
                linkableBlockIndent = -1;
            }

            // detect route id
            if (trimmed.startsWith("id:") && !trimmed.startsWith("id: \"\"")) {
                String val = extractYamlValue(trimmed, "id");
                if (val != null && !val.isEmpty()) {
                    currentRouteId = val;
                    routeIdIndent = indent;
                }
                continue;
            }

            // detect from: with inline URI
            if (trimmed.startsWith("from:") || trimmed.startsWith("- from:")) {
                inLinkableBlock = false;
                linkableBlockIndent = -1;
                String inlineUri = extractInlineUri(trimmed, "from");
                if (inlineUri != null) {
                    emitRouteEntry(fromEntries, kameletRouteId(kamelet, currentRouteId), kameletFromUri(kamelet, inlineUri),
                            filePath, i);
                } else {
                    pendingFromLine = i;
                }
                continue;
            }

            // detect uri: line following a from: block
            if (pendingFromLine >= 0 && trimmed.startsWith("uri:")) {
                String uri = extractYamlValue(trimmed, "uri");
                if (uri != null) {
                    emitRouteEntry(fromEntries, kameletRouteId(kamelet, currentRouteId), kameletFromUri(kamelet, uri),
                            filePath, pendingFromLine);
                }
                pendingFromLine = -1;
                continue;
            }

            // reset pending from if we've moved past it
            if (pendingFromLine >= 0 && indent <= lineIndent(lines.get(pendingFromLine))) {
                pendingFromLine = -1;
            }

            // reset route id when a new route block starts
            if (trimmed.startsWith("- route:") || trimmed.equals("route:")) {
                currentRouteId = null;
                routeIdIndent = -1;
            }

            // detect linkable keywords (to, toD, wireTap, etc.) and index their URIs
            for (String kw : LINKABLE_KEYWORDS) {
                String prefix1 = kw + ":";
                String prefix2 = "- " + kw + ":";
                if (trimmed.startsWith(prefix1) || trimmed.startsWith(prefix2)) {
                    String after = trimmed.startsWith(prefix2)
                            ? trimmed.substring(prefix2.length()).trim()
                            : trimmed.substring(prefix1.length()).trim();
                    if (!after.isEmpty() && !after.equals("{") && !after.startsWith("#")) {
                        String uri = unquote(after);
                        String toUri = DiagramSupport.stripQueryParams(uri);
                        if (toUri != null && !toUri.isEmpty()) {
                            toEntries.add(new ToEntry(
                                    currentRouteId != null ? currentRouteId : "", toUri, filePath, i,
                                    SendHow.of(kw, uri, false)));
                        }
                    } else {
                        inLinkableBlock = true;
                        linkableBlockIndent = indent;
                        blockKeyword = kw;
                        blockStart = i;
                    }
                    break;
                }
            }

            // uri: under a linkable block → index it as a to entry
            if (inLinkableBlock && isUriLine(trimmed)) {
                String val = extractYamlValue(uriLine(trimmed), "uri");
                if (val != null && !val.isEmpty()) {
                    String toUri = DiagramSupport.stripQueryParams(val);
                    if (toUri != null && !toUri.isEmpty()) {
                        toEntries.add(new ToEntry(
                                currentRouteId != null ? currentRouteId : "", toUri, filePath, i,
                                SendHow.of(blockKeyword, val, SendHow.blockSaysInOut(lines, blockStart, linkableBlockIndent))));
                    }
                }
            }
        }
    }

    /** The metadata.name of a Kamelet file, or null. */
    static String kameletName(List<String> lines) {
        boolean metadata = false;
        for (String line : lines) {
            if (line.isBlank() || line.trim().startsWith("#")) {
                continue;
            }
            if (lineIndent(line) == 0) {
                metadata = line.trim().equals("metadata:");
            } else if (metadata && line.trim().startsWith("name:")) {
                String name = extractYamlValue(line.trim(), "name");
                return name != null && !name.isEmpty() ? name : null;
            }
        }
        return null;
    }

    private static String kameletRouteId(String kamelet, String routeId) {
        return kamelet != null && (routeId == null || routeId.isEmpty()) ? kamelet : routeId;
    }

    /** An action or a sink is entered from kamelet:source: the routes reach it as kamelet:<its name>. */
    private static String kameletFromUri(String kamelet, String uri) {
        return kamelet != null && (uri.equals("kamelet:source") || uri.startsWith("kamelet:source?"))
                ? "kamelet:" + kamelet : uri;
    }

    private void emitRouteEntry(List<RouteEntry> index, String routeId, String fromUri, String filePath, int fromLine) {
        String baseUri = DiagramSupport.stripQueryParams(fromUri);
        if (baseUri == null || baseUri.isEmpty()) {
            return;
        }
        if (routeId == null || routeId.isEmpty()) {
            // a route without an id is named by its from endpoint, with the component so file:src/main/data
            // does not read as a folder name
            int colon = baseUri.indexOf(':');
            routeId = colon > 0 && baseUri.startsWith("//", colon + 1)
                    ? baseUri.substring(0, colon + 1) + baseUri.substring(colon + 3) : baseUri;
        }
        index.add(new RouteEntry(routeId, baseUri, filePath, fromLine));
    }

    /** The jump links of a file: to the routes its steps send to or are called from, and to the beans it refers to. */
    Map<Integer, JumpLink> computeJumpLinks(Path currentFile) {
        Map<Integer, JumpLink> result = new LinkedHashMap<>(computeRouteJumpLinks(currentFile));
        ProjectBeans beans = projectBeans();
        List<String> lines;
        try {
            lines = Files.readAllLines(currentFile, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return result;
        }
        for (int i = 0; i < lines.size(); i++) {
            ProjectBeans.Location bean = beans.refOn(lines.get(i));
            if (bean != null && !(bean.filePath().equals(currentFile.toString()) && bean.line() == i)) {
                result.putIfAbsent(i, new JumpLink(bean.label(), bean.filePath(), bean.line()));
            }
        }
        return result;
    }

    /** The beans the project declares, for ${bean:..} in simple expressions (CAMEL-25242). */
    private List<CompletionItem> beanItems() {
        List<CompletionItem> items = new ArrayList<>();
        for (ProjectBeans.Location bean : projectBeans().beans()) {
            String where = "Declared in " + Path.of(bean.filePath()).getFileName() + ":" + (bean.line() + 1);
            items.add(new CompletionItem(
                    bean.label(), bean.type() != null ? where + " as " + bean.type() : where, bean.type(), null, false,
                    null, null, false));
        }
        return items;
    }

    /** The beans and classes the project declares, read again when a file of the project changed. */
    ProjectBeans projectBeans() {
        long now = MonotonicClock.millis();
        if (now - projectBeansChecked < 2000) {
            // the quick doc asks on every frame: look at the files at most every 2 seconds
            return projectBeans;
        }
        projectBeansChecked = now;
        List<Path> files = routeSources();
        long stamp = files.size();
        for (Path f : files) {
            stamp = 31 * stamp + modified(f) + f.hashCode();
        }
        if (stamp != projectBeansStamp) {
            projectBeans = ProjectBeans.scan(files);
            projectBeansStamp = stamp;
        }
        return projectBeans;
    }

    /**
     * The quick doc of a line with what the project knows about it put first: the body types its steps have been
     * reached with, the values of its property placeholders and where the bean it refers to is declared.
     */
    private SourceViewer.EditQuickDocProvider withProjectDocs(SourceViewer.EditQuickDocProvider provider) {
        return (lines, row) -> {
            List<DocEntry> base = provider.provideForLine(lines, row);
            if (row < 0 || row >= lines.size()) {
                return base;
            }
            List<DocEntry> extra = new ArrayList<>();
            // the body types the steps of the line have been reached with, while it runs as shown (CAMEL-25897), and
            // what the Kamelet the line calls takes (CAMEL-27475)
            extra.addAll(sourceViewer.liveColumn().docs(row));
            extra.addAll(assist.placeholderDocs(lines.get(row)));
            ProjectBeans.Location bean = projectBeans().refOn(lines.get(row));
            if (bean != null) {
                extra.add(new DocEntry(ProjectBeans.describe(bean), false, "Bean"));
            }
            if (extra.isEmpty()) {
                return base;
            }
            if (base != null) {
                extra.addAll(base);
            }
            return extra;
        };
    }

    private Map<Integer, JumpLink> computeRouteJumpLinks(Path currentFile) {
        if (routeIndex.isEmpty()) {
            return Collections.emptyMap();
        }

        List<String> lines;
        try {
            lines = Files.readAllLines(currentFile, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return Collections.emptyMap();
        }

        String currentFilePath = currentFile.toString();
        Map<Integer, JumpLink> result = new LinkedHashMap<>();
        Map<String, String> runtime = SendHow.runtime(ctx);

        Map<String, RouteEntry> fromUriToRoute = new HashMap<>();
        for (RouteEntry re : routeIndex) {
            fromUriToRoute.put(re.fromUri(), re);
        }

        if (currentFilePath.endsWith(".java") || currentFilePath.toLowerCase().endsWith(".xml")) {
            // the steps of a Java or XML route are in the index with their lines, as the parser read them
            for (ToEntry te : toIndex) {
                if (currentFilePath.equals(te.filePath())) {
                    RouteEntry target = fromUriToRoute.get(te.toUri());
                    if (target != null && !target.routeId().equals(te.routeId())) {
                        result.putIfAbsent(te.toLine(),
                                new JumpLink(target.routeId(), target.filePath(), target.fromLine())
                                        .withHow(SendHow.how(te.routeId(), target.routeId(), te.how(), runtime)));
                    }
                }
            }
            addReverseLinks(currentFilePath, result, runtime);
            return result;
        }

        // forward links: to/toD/wireTap → target route's from
        boolean inLinkableBlock = false;
        int linkableBlockIndent = -1;
        String blockKeyword = null;
        int blockStart = -1;
        String currentRouteId = null;

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }

            int indent = lineIndent(line);

            if (linkableBlockIndent >= 0 && indent <= linkableBlockIndent) {
                inLinkableBlock = false;
                linkableBlockIndent = -1;
            }

            if (trimmed.startsWith("id:") && !trimmed.startsWith("id: \"\"")) {
                String val = extractYamlValue(trimmed, "id");
                if (val != null && !val.isEmpty()) {
                    currentRouteId = val;
                }
            }

            if (trimmed.startsWith("from:") || trimmed.startsWith("- from:")) {
                inLinkableBlock = false;
                linkableBlockIndent = -1;
                continue;
            }

            String uri = null;
            String how = null;
            for (String kw : LINKABLE_KEYWORDS) {
                String prefix1 = kw + ":";
                String prefix2 = "- " + kw + ":";
                if (trimmed.startsWith(prefix1) || trimmed.startsWith(prefix2)) {
                    String after = trimmed.startsWith(prefix2)
                            ? trimmed.substring(prefix2.length()).trim()
                            : trimmed.substring(prefix1.length()).trim();
                    if (!after.isEmpty() && !after.equals("{") && !after.startsWith("#")) {
                        uri = unquote(after);
                        how = SendHow.of(kw, uri, false);
                    } else {
                        inLinkableBlock = true;
                        linkableBlockIndent = indent;
                        blockKeyword = kw;
                        blockStart = i;
                    }
                    break;
                }
            }

            if (uri == null && inLinkableBlock && isUriLine(trimmed)) {
                String val = extractYamlValue(uriLine(trimmed), "uri");
                if (val != null && !val.isEmpty()) {
                    uri = val;
                    how = SendHow.of(blockKeyword, val, SendHow.blockSaysInOut(lines, blockStart, linkableBlockIndent));
                }
            }

            if (uri != null) {
                String baseUri = DiagramSupport.stripQueryParams(uri);
                RouteEntry target = fromUriToRoute.get(baseUri);
                if (target != null && !target.routeId().equals(currentRouteId)) {
                    result.put(i, new JumpLink(target.routeId(), target.filePath(), target.fromLine())
                            .withHow(SendHow.how(currentRouteId, target.routeId(), how, runtime)));
                }
            }
        }

        addReverseLinks(currentFilePath, result, runtime);
        return result;
    }

    /**
     * Reverse links: a from line to the route that sends to it (jumps to the caller's to line), or when several do, to
     * a popup to choose one of them: a Kamelet or a direct: route used by more than one route.
     */
    private void addReverseLinks(
            String currentFilePath, Map<Integer, JumpLink> result, Map<String, String> runtime) {
        for (RouteEntry re : routeIndex) {
            if (!currentFilePath.equals(re.filePath())) {
                continue;
            }
            List<ToEntry> callers = callers(re);
            if (callers.size() == 1) {
                ToEntry te = callers.get(0);
                String callerRouteId = te.routeId().isEmpty() ? "route" : te.routeId();
                result.putIfAbsent(re.fromLine(), new JumpLink(callerRouteId, te.filePath(), te.toLine())
                        .withHow(SendHow.how(te.routeId(), re.routeId(), te.how(), runtime)));
            } else if (callers.size() > 1) {
                result.putIfAbsent(re.fromLine(),
                        new JumpLink(callers.size() + " callers", null, -1, re.fromUri()));
            }
        }
    }

    /**
     * The endpoint a route consumes from or sends to on the line selected in the viewer, as the route index has it
     * (direct:billing, seda:orders); null when the line has none.
     */
    String endpointOnSelectedLine() {
        String file = sourceViewer.getCurrentFilePath();
        int line = sourceViewer.getSelectedLine();
        if (file == null) {
            return null;
        }
        for (RouteEntry re : routeIndex) {
            if (file.equals(re.filePath()) && re.fromLine() == line) {
                return re.fromUri();
            }
        }
        for (ToEntry te : toIndex) {
            if (file.equals(te.filePath()) && te.toLine() == line) {
                return te.toUri();
            }
        }
        return null;
    }

    /**
     * Lists where the endpoint of the selected line is used: the routes that consume from it and those that send to it.
     */
    private void openUsages() {
        buildRouteIndex();
        String uri = endpointOnSelectedLine();
        if (uri == null) {
            if (ctx.notificationCallback != null) {
                ctx.notificationCallback.accept("No endpoint of a route on this line", false);
            }
            return;
        }
        // the line the popup is opened on is not one of the places to go to
        List<GotoRoutePopup.RouteItem> items = withoutLine(usagesOf(uri),
                sourceViewer.getCurrentFilePath(), sourceViewer.getSelectedLine());
        if (items.isEmpty()) {
            if (ctx.notificationCallback != null) {
                ctx.notificationCallback.accept(uri + " is used only here", false);
            }
            return;
        }
        gotoRoutePopup.openItems(items, "Usages of " + uri);
    }

    /** The places without the one at the line of the file. */
    static List<GotoRoutePopup.RouteItem> withoutLine(List<GotoRoutePopup.RouteItem> items, String file, int line) {
        List<GotoRoutePopup.RouteItem> answer = new ArrayList<>();
        for (GotoRoutePopup.RouteItem item : items) {
            if (!(item.filePath().equals(file) && item.fromLine() == line)) {
                answer.add(item);
            }
        }
        return answer;
    }

    /** The routes that consume from the endpoint and the steps that send to it. */
    List<GotoRoutePopup.RouteItem> usagesOf(String uri) {
        List<GotoRoutePopup.RouteItem> items = new ArrayList<>();
        for (RouteEntry re : routeIndex) {
            if (uri.equals(re.fromUri())) {
                items.add(new GotoRoutePopup.RouteItem(re.routeId(), "from " + uri, re.filePath(), re.fromLine()));
            }
        }
        for (ToEntry te : toIndex) {
            if (uri.equals(te.toUri())) {
                String routeId = te.routeId().isEmpty() ? "route" : te.routeId();
                items.add(new GotoRoutePopup.RouteItem(routeId, "to " + uri, te.filePath(), te.toLine()));
            }
        }
        return items;
    }

    private void openFileAt(String targetFilePath, int targetLine) {
        String currentFile = sourceViewer.getCurrentFilePath();
        if (currentFile != null && currentFile.equals(targetFilePath)) {
            sourceViewer.goToLine(targetLine);
            return;
        }
        if (sourceViewer.isEditMode() && sourceViewer.isDirty()) {
            if (ctx.notificationCallback != null) {
                ctx.notificationCallback.accept("Save or discard edits before navigating to another file", false);
            }
            return;
        }
        Path target = Path.of(targetFilePath);
        if (entries.stream().noneMatch(e -> !e.directory() && e.path().equals(targetFilePath))
                && target.getParent() != null && Files.isDirectory(target.getParent())) {
            // a route in another folder of the project: show that folder, with the file selected
            loadDirectory(target.getParent(), target.getFileName().toString());
        }
        for (int idx = 0; idx < entries.size(); idx++) {
            FilesBrowser.FileEntry entry = entries.get(idx);
            if (!entry.directory() && entry.path().equals(targetFilePath)) {
                listState.select(idx);
                Path filePath = Path.of(entry.path());
                configureEditAssist(filePath);
                sourceViewer.loadFile(filePath);
                sourceViewer.setJumpLinks(computeJumpLinks(filePath));
                sourceViewer.goToLine(targetLine);
                focusOnViewer = true;
                break;
            }
        }
    }

    private void handleJumpLink(JumpLink link) {
        if (link.callersOf() != null) {
            // sent to from more than one place: choose which
            gotoRoutePopup.openItems(callersOf(link.callersOf()), "Callers of " + link.callersOf());
            return;
        }
        openFileAt(link.filePath(), link.targetLine());
    }

    /** The steps of other routes that send to the endpoint a route consumes from. */
    List<GotoRoutePopup.RouteItem> callersOf(String uri) {
        List<GotoRoutePopup.RouteItem> items = new ArrayList<>();
        for (RouteEntry re : routeIndex) {
            if (uri.equals(re.fromUri())) {
                for (ToEntry te : callers(re)) {
                    String routeId = te.routeId().isEmpty() ? "route" : te.routeId();
                    items.add(new GotoRoutePopup.RouteItem(routeId, "to " + uri, te.filePath(), te.toLine()));
                }
                break;
            }
        }
        return items;
    }

    /** The steps of the other routes that send to the route. */
    private List<ToEntry> callers(RouteEntry re) {
        List<ToEntry> answer = new ArrayList<>();
        for (ToEntry te : toIndex) {
            if (!te.routeId().equals(re.routeId()) && re.fromUri().equals(te.toUri())) {
                answer.add(te);
            }
        }
        return answer;
    }

    /** A uri: line, also as the first key of a list item: - uri: direct:billing in the cases of a switch. */
    private static boolean isUriLine(String trimmed) {
        return trimmed.startsWith("uri:") || trimmed.startsWith("- uri:");
    }

    private static String uriLine(String trimmed) {
        return trimmed.startsWith("- ") ? trimmed.substring(2).trim() : trimmed;
    }

    static String extractYamlValue(String trimmed, String key) {
        String prefix = key + ":";
        if (!trimmed.startsWith(prefix)) {
            return null;
        }
        String val = trimmed.substring(prefix.length()).trim();
        return unquote(val);
    }

    private static String extractInlineUri(String trimmed, String key) {
        String prefix = trimmed.startsWith("- ") ? "- " + key + ":" : key + ":";
        if (!trimmed.startsWith(prefix)) {
            return null;
        }
        String val = trimmed.substring(prefix.length()).trim();
        if (val.isEmpty() || val.equals("{") || val.startsWith("#")) {
            return null;
        }
        return unquote(val);
    }

    private static String unquote(String val) {
        if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
            return val.substring(1, val.length() - 1);
        }
        if (val.length() >= 2 && val.startsWith("'") && val.endsWith("'")) {
            return val.substring(1, val.length() - 1);
        }
        return val;
    }

    static int lineIndent(String line) {
        int indent = 0;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == ' ') {
                indent++;
            } else {
                break;
            }
        }
        return indent;
    }
}
