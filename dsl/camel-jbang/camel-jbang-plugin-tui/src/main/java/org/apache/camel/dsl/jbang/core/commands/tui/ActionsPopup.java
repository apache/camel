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
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

import dev.tamboui.layout.Rect;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Span;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.MouseEvent;
import dev.tamboui.tui.event.MouseEventKind;
import dev.tamboui.widgets.Clear;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.block.BorderType;
import dev.tamboui.widgets.block.Borders;
import dev.tamboui.widgets.list.ListItem;
import dev.tamboui.widgets.list.ListState;
import dev.tamboui.widgets.list.ListWidget;
import dev.tamboui.widgets.list.ScrollMode;
import dev.tamboui.widgets.scrollbar.ScrollbarState;
import org.apache.camel.dsl.jbang.core.common.ExampleHelper;
import org.apache.camel.util.json.JsonObject;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hint;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hintLast;

class ActionsPopup {

    enum Action {
        GOTO_TAB,
        SWITCH_INTEGRATION,
        SEND_MESSAGE,
        REPLAY_MESSAGES,
        RUN_EXAMPLE,
        BROWSE_RECIPES,
        OPEN_PROJECT,
        RUN_INFRA,
        BROWSE_FILES,
        DOCTOR,
        RESET_STATS,
        SHELL,
        QUIT,
        SCREEN_SUBMENU,
        SETTINGS,
        MCP_SUBMENU,
        BACK,
        SCREENSHOT,
        // the next theme of the list (each step is saved to the user config); toggle-theme still works
        NEXT_THEME,
        THEMES_SUBMENU,
        RESET_SCREEN,
        TAPE_RECORDING,
        TAPE_INSTRUCTIONS,
        CAPTION,
        SHOW_KEYSTROKES,
        CAMEL_ANIMATION,
        SETUP_AI,
        MCP_INFO,
        MCP_LOG,
        AI_LOG,
        AI_PROMPT
    }

    private final Supplier<Set<String>> runningNames;
    private final Supplier<List<IntegrationInfo>> integrations;
    private final Supplier<List<InfraInfo>> infraServices;
    private final Runnable screenshotAction;
    private final Runnable toggleKeystrokes;
    private final Supplier<Boolean> keystrokesEnabled;
    private final Runnable toggleTapeRecording;
    private final Runnable burstCallback;
    private Runnable resetStatsAction;
    private Runnable resetScreenAction;
    private Runnable themeRefreshAction;
    private Runnable openShellAction;
    private Runnable openAiPromptAction;
    private Runnable browseFilesAction;
    private Runnable camelAnimationAction;
    private Runnable switchIntegrationAction;
    private Runnable quitAction;
    private final Supplier<Boolean> tapeRecordingActive;
    private MonitorContext ctx;
    private boolean mcpEnabled;
    private int mcpPort;
    private Supplier<String> mcpConnectedClient;
    private Supplier<List<TuiMcpServer.LogEntry>> mcpActivityLog;

    private boolean showActionsMenu;
    private final ListState actionsMenuState = new ListState();
    private String currentSubmenu;
    private int savedMainSelection;
    // Absolute bounds of the single-line list popups captured during render, used to hit-test clicks.
    private Rect actionsMenuRect;
    // the menus scroll to the selection when a short terminal cannot show every item
    private final ScrollbarState menuScrollbarState = new ScrollbarState();

    private final GotoTabPopup gotoTabPopup = new GotoTabPopup();
    private final ThemePopup themePopup = new ThemePopup();
    private final SettingsPopup settingsPopup = new SettingsPopup();
    private final DocViewerPopup docViewerPopup = new DocViewerPopup();
    private final OptionsViewerPopup optionsViewerPopup = new OptionsViewerPopup();

    private final ExampleBrowserPopup exampleBrowserPopup;
    private final RecipeBrowserPopup recipeBrowserPopup;
    private final RunOptionsForm runOptionsForm = new RunOptionsForm();
    private final InfraBrowserPopup infraBrowserPopup;
    private final FolderInputPopup folderInputPopup;

    private final McpLogPopup mcpLogPopup = new McpLogPopup();
    private final AiLogPopup aiLogPopup = new AiLogPopup();

    private final DoctorPopup doctorPopup = new DoctorPopup();
    private final FolderBrowser sendFileBrowser = new FolderBrowser();
    private final SendMessagePopup sendMessagePopup = new SendMessagePopup();
    private final ReplayForm replayForm = new ReplayForm();
    private final RecordForm recordForm = new RecordForm();
    private final StopAllPopup stopAllPopup;
    private final CaptionOverlay captionOverlay;

    private final LaunchManager launchManager;
    private IntegrationInfo pendingPhantomRun;
    private BiConsumer<String, Boolean> notificationCallback;
    private String preSelectedRouteId;

    ActionsPopup(Supplier<Set<String>> runningNames, Supplier<List<IntegrationInfo>> integrations,
                 Supplier<List<InfraInfo>> infraServices, CaptionOverlay captionOverlay,
                 Runnable screenshotAction, Runnable toggleKeystrokes, Supplier<Boolean> keystrokesEnabled,
                 Runnable toggleTapeRecording, Supplier<Boolean> tapeRecordingActive,
                 Runnable burstCallback, Set<String> stoppingPids) {
        this.runningNames = runningNames;
        this.integrations = integrations;
        runOptionsForm.setIntegrations(integrations);
        this.infraServices = infraServices;
        this.captionOverlay = captionOverlay;
        this.screenshotAction = screenshotAction;
        this.toggleKeystrokes = toggleKeystrokes;
        this.keystrokesEnabled = keystrokesEnabled;
        this.toggleTapeRecording = toggleTapeRecording;
        this.tapeRecordingActive = tapeRecordingActive;
        this.burstCallback = burstCallback;
        this.stopAllPopup = new StopAllPopup(integrations, infraServices, burstCallback, stoppingPids);
        docViewerPopup.setIntegrations(integrations);
        this.launchManager = new LaunchManager(infraServices);
        launchManager.setFailureLogCallback(this::showFailureLog);
        this.exampleBrowserPopup = new ExampleBrowserPopup(docViewerPopup, launchManager);
        exampleBrowserPopup.setBurstCallback(burstCallback);
        exampleBrowserPopup.setOnNameInputRequest(this::openExampleNameInput);
        this.recipeBrowserPopup = new RecipeBrowserPopup(launchManager);
        this.infraBrowserPopup = new InfraBrowserPopup(infraServices, launchManager);
        infraBrowserPopup.setBurstCallback(burstCallback);
        this.folderInputPopup = new FolderInputPopup(launchManager);
        folderInputPopup.setBurstCallback(burstCallback);
        folderInputPopup.setInfraCatalogClearer(infraBrowserPopup::clearCatalog);
        sendMessagePopup.setFileBrowser(sendFileBrowser);
    }

    private void openRecipeBrowser() {
        var selected = ctx != null ? ctx.findSelectedIntegration() : null;
        Path projectDirectory = selected != null && selected.directory != null
                && !selected.directory.isBlank() ? Path.of(selected.directory) : Path.of(".");
        recipeBrowserPopup.setProjectDirectory(projectDirectory);
        recipeBrowserPopup.open();
    }

    void setContext(MonitorContext ctx) {
        this.ctx = ctx;
        // a Citrus test says when it starts and ends, and the integration it starts is selected once it is up
        ctx.citrusTestRuns.setNotifier(this::setNotification);
        ctx.citrusTestRuns.setAutoSelect(launchManager::autoSelect);
        ctx.messageReplays.setNotifier(this::setNotification);
        ctx.changeReplay = this::openReplay;
        ctx.messageRecordings.setNotifier(this::setNotification);
        ctx.recordMessages = this::recordMessages;
        ctx.onProjectOpened = docViewerPopup::closeFailureLog;
        docViewerPopup.setContext(ctx);
        folderInputPopup.setContext(ctx);
    }

    LaunchManager getLaunchManager() {
        return launchManager;
    }

    void setPreSelectedRouteId(String routeId) {
        this.preSelectedRouteId = routeId;
    }

    void setResetStatsAction(Runnable resetStatsAction) {
        this.resetStatsAction = resetStatsAction;
    }

    void setResetScreenAction(Runnable resetScreenAction) {
        this.resetScreenAction = resetScreenAction;
    }

    void setThemeRefreshAction(Runnable themeRefreshAction) {
        this.themeRefreshAction = themeRefreshAction;
        themePopup.setThemeRefreshAction(themeRefreshAction);
    }

    void setOpenShellAction(Runnable openShellAction) {
        this.openShellAction = openShellAction;
    }

    void setOpenAiPromptAction(Runnable openAiPromptAction) {
        this.openAiPromptAction = openAiPromptAction;
    }

    void setBrowseFilesAction(Runnable browseFilesAction) {
        this.browseFilesAction = browseFilesAction;
    }

    void setCamelAnimationAction(Runnable camelAnimationAction) {
        this.camelAnimationAction = camelAnimationAction;
    }

    void setSwitchIntegrationAction(Runnable switchIntegrationAction) {
        this.switchIntegrationAction = switchIntegrationAction;
    }

    /**
     * What the Quit entry does: the monitor's own quit path, confirmation included, so quitting is one menu away on
     * every tab and in every input field where {@code q} is taken.
     */
    void setQuitAction(Runnable quitAction) {
        this.quitAction = quitAction;
    }

    void setGotoTabSupport(List<TabRegistry.TabEntry> entries, Runnable callback) {
        gotoTabPopup.setTabEntries(entries, callback);
        settingsPopup.setTabEntries(entries);
    }

    void setActiveTabFilter(
            java.util.function.Supplier<IntegrationInfo> integrationSupplier,
            java.util.function.Supplier<List<TabRegistry.MoreTab>> moreTabsSupplier) {
        gotoTabPopup.setActiveTabFilter(integrationSupplier, moreTabsSupplier);
    }

    void setClearScreenAction(Runnable clearScreen) {
        settingsPopup.setClearScreen(clearScreen);
    }

    void setMonitorContext(MonitorContext ctx) {
        settingsPopup.setMonitorContext(ctx);
    }

    void setMcpEnabled(
            boolean enabled, int port, Supplier<String> connectedClient,
            Supplier<List<TuiMcpServer.LogEntry>> activityLog, Supplier<Integer> toolCallCount) {
        this.mcpEnabled = enabled;
        this.mcpPort = port;
        this.mcpConnectedClient = connectedClient;
        this.mcpActivityLog = activityLog;
        mcpLogPopup.setActivityLog(activityLog);
        mcpLogPopup.setToolCallCount(toolCallCount);
        doctorPopup.setMcpState(enabled, port, connectedClient);
        docViewerPopup.setMcpState(port, connectedClient);
    }

    void setAiActivityLog(Supplier<List<AiPanel.LogEntry>> activityLog) {
        aiLogPopup.setActivityLog(activityLog);
    }

    private int visualActionCount() {
        return buildVisualActionList().size();
    }

    private boolean isDividerIndex(int visualIndex) {
        List<Action> flat = buildVisualActionList();
        return visualIndex >= 0 && visualIndex < flat.size() && flat.get(visualIndex) == null;
    }

    private Action resolveAction(int visualIndex) {
        List<Action> flat = buildVisualActionList();
        if (visualIndex >= 0 && visualIndex < flat.size()) {
            return flat.get(visualIndex);
        }
        return null;
    }

    private List<Action> buildVisualActionList() {
        if ("screen".equals(currentSubmenu)) {
            return buildScreenSubmenuList();
        }
        if ("mcp".equals(currentSubmenu)) {
            return buildMcpSubmenuList();
        }
        return buildMainMenuList();
    }

    private List<Action> buildMainMenuList() {
        List<Action> flat = new ArrayList<>();
        flat.add(Action.GOTO_TAB);
        flat.add(Action.SWITCH_INTEGRATION);
        flat.add(null);
        flat.addAll(List.of(Action.SEND_MESSAGE, Action.REPLAY_MESSAGES, Action.RUN_EXAMPLE, Action.BROWSE_RECIPES,
                Action.OPEN_PROJECT, Action.RUN_INFRA, Action.BROWSE_FILES));
        flat.add(null);
        flat.addAll(List.of(Action.DOCTOR, Action.RESET_STATS, Action.SCREEN_SUBMENU, Action.SETTINGS));
        flat.add(null);
        flat.add(Action.MCP_SUBMENU);
        flat.add(null);
        flat.add(Action.SHELL);
        flat.add(Action.QUIT);
        return flat;
    }

    private List<Action> buildScreenSubmenuList() {
        List<Action> flat = new ArrayList<>();
        flat.add(Action.BACK);
        flat.add(null);
        flat.addAll(List.of(Action.THEMES_SUBMENU, Action.SCREENSHOT, Action.RESET_SCREEN));
        flat.add(null);
        flat.addAll(List.of(Action.TAPE_RECORDING, Action.TAPE_INSTRUCTIONS, Action.CAPTION, Action.SHOW_KEYSTROKES));
        flat.add(null);
        flat.add(Action.CAMEL_ANIMATION);
        return flat;
    }

    private List<Action> buildMcpSubmenuList() {
        List<Action> flat = new ArrayList<>();
        flat.add(Action.BACK);
        flat.add(null);
        flat.addAll(List.of(Action.AI_PROMPT, Action.SETUP_AI, Action.AI_LOG));
        if (mcpEnabled) {
            flat.add(null);
            flat.addAll(List.of(Action.MCP_INFO, Action.MCP_LOG));
        }
        return flat;
    }

    private void navigateActionsMenu(int direction) {
        int total = visualActionCount();
        Integer current = actionsMenuState.selected();
        int next = (current != null ? current : 0) + direction;
        next = Math.max(0, Math.min(next, total - 1));
        while (isDividerIndex(next) && next > 0 && next < total - 1) {
            next += direction;
        }
        next = Math.max(0, Math.min(next, total - 1));
        if (!isDividerIndex(next)) {
            actionsMenuState.select(next);
        }
    }

    private void navigateActionsMenuToSection(int direction) {
        int total = visualActionCount();
        Integer current = actionsMenuState.selected();
        int pos = current != null ? current : 0;
        // move until we hit a divider
        pos += direction;
        while (pos > 0 && pos < total - 1 && !isDividerIndex(pos)) {
            pos += direction;
        }
        // skip past the divider to the first item in the section
        if (isDividerIndex(pos)) {
            pos += direction;
        }
        pos = Math.max(0, Math.min(pos, total - 1));
        if (!isDividerIndex(pos)) {
            actionsMenuState.select(pos);
        }
    }

    boolean isVisible() {
        return showActionsMenu || themePopup.isVisible() || gotoTabPopup.isVisible() || settingsPopup.isVisible()
                || exampleBrowserPopup.isVisible() || recipeBrowserPopup.isVisible()
                || folderInputPopup.isVisible()
                || runOptionsForm.isVisible()
                || docViewerPopup.isVisible()
                || optionsViewerPopup.isVisible()
                || infraBrowserPopup.isVisible()
                || mcpLogPopup.isVisible() || aiLogPopup.isVisible() || doctorPopup.isVisible()
                || sendMessagePopup.isVisible() || replayForm.isVisible() || recordForm.isVisible()
                || stopAllPopup.isVisible()
                || captionOverlay.isInlineMode();
    }

    SelectionContext getSelectionContext() {
        if (themePopup.isVisible()) {
            return themePopup.getSelectionContext();
        }
        if (gotoTabPopup.isVisible()) {
            return gotoTabPopup.getSelectionContext();
        }
        if (infraBrowserPopup.isBrowserVisible()) {
            return infraBrowserPopup.getSelectionContext();
        }
        if (exampleBrowserPopup.isVisible()) {
            return exampleBrowserPopup.getSelectionContext();
        }
        if (recipeBrowserPopup.isVisible()) {
            return recipeBrowserPopup.getSelectionContext();
        }
        if (showActionsMenu) {
            List<String> items = getActionLabels();
            Integer sel = actionsMenuState.selected();
            return new SelectionContext("popup", items, sel != null ? sel : -1, visualActionCount(), "Actions");
        }
        return null;
    }

    String getPendingAutoSelect() {
        return launchManager.getPendingAutoSelect();
    }

    void clearPendingAutoSelect() {
        launchManager.clearPendingAutoSelect();
    }

    List<String> getActionLabels() {
        List<String> labels = new ArrayList<>();
        if ("screen".equals(currentSubmenu)) {
            labels.add("..");
            labels.add("───");
            labels.add("Themes...");
            labels.add("Take Screenshot");
            labels.add("Reset Screen");
            labels.add("───");
            labels.add(tapeRecordingActive.get() ? "Stop Tape Recording" : "Start Tape Recording");
            labels.add("Tape Recording Guide");
            labels.add("Caption...");
            labels.add(keystrokesEnabled.get() ? "Hide Keystrokes" : "Show Keystrokes");
            labels.add("───");
            labels.add("Camel Animation");
            return labels;
        }
        if ("mcp".equals(currentSubmenu)) {
            labels.add("..");
            labels.add("───");
            labels.add("AI Prompt");
            labels.add("Setup AI");
            labels.add("AI Log");
            if (mcpEnabled) {
                labels.add("───");
                labels.add("MCP Info");
                labels.add("MCP Log");
            }
            return labels;
        }
        // Main menu
        labels.add("Go to... (Shift+F2)");
        labels.add("Switch Integration (F3)");
        labels.add("───");
        labels.add("Send Message");
        labels.add("Replay Messages...");
        labels.add("Run an Example...");
        labels.add("Browse Recipes...");
        labels.add("Open Project...");
        labels.add("Run Dev/Infra Service...");
        labels.add("Browse Files...");
        labels.add("───");
        labels.add("Run Doctor");
        labels.add("Reset Stats");
        labels.add("Screen...");
        labels.add("Settings...");
        labels.add("───");
        labels.add(mcpEnabled ? "AI & MCP..." : "AI...");
        labels.add("───");
        labels.add("Shell");
        labels.add("Quit");
        return labels;
    }

    void open() {
        showActionsMenu = true;
        currentSubmenu = null;
        actionsMenuState.select(0);
    }

    void openGotoTab() {
        gotoTabPopup.open();
    }

    void close() {
        showActionsMenu = false;
        currentSubmenu = null;
        themePopup.close();
        gotoTabPopup.close();
        settingsPopup.close();
        exampleBrowserPopup.close();
        recipeBrowserPopup.close();
        folderInputPopup.close();
        runOptionsForm.close();
        docViewerPopup.close();
        infraBrowserPopup.close();
        mcpLogPopup.close();
        aiLogPopup.close();
        doctorPopup.close();
        sendMessagePopup.close();
        replayForm.close();
        recordForm.close();
        stopAllPopup.close();
        captionOverlay.close();
    }

    void setNotificationCallback(BiConsumer<String, Boolean> callback) {
        this.notificationCallback = callback;
        launchManager.setNotificationCallback(callback);
        exampleBrowserPopup.setNotificationCallback(callback);
        infraBrowserPopup.setNotificationCallback(callback);
        folderInputPopup.setNotificationCallback(callback);
    }

    void handlePaste(String text) {
        if (sendMessagePopup.isVisible()) {
            sendMessagePopup.handlePaste(text);
        } else if (replayForm.isVisible()) {
            replayForm.handlePaste(text);
        } else if (recordForm.isVisible()) {
            recordForm.handlePaste(text);
        }
    }

    boolean handleKeyEvent(KeyEvent ke) {
        if (handleChildPopupKeys(ke)) {
            return true;
        }
        if (showActionsMenu) {
            return handleMenuKeys(ke);
        }
        return false;
    }

    /**
     * Routes the key to whichever child popup or overlay is currently open (send message, logs, doc viewer, options,
     * infra browser, run options, folder input, examples, caption, stop-all, doctor, theme, go-to tab, settings).
     */
    private boolean handleChildPopupKeys(KeyEvent ke) {
        if (sendMessagePopup.isVisible()) {
            if (ke.isKey(KeyCode.F5) && !sendFileBrowser.isVisible()) {
                sendMessagePopup.doSend(ctx, ctx.backgroundExecutor);
            } else {
                sendMessagePopup.handleKeyEvent(ke);
            }
            return true;
        }
        if (replayForm.isVisible()) {
            MessageReplays.Request request = replayForm.handleKeyEvent(ke);
            if (request != null) {
                ctx.messageReplays.run(request, replayForm.messages());
                if (ctx.showReplay != null) {
                    ctx.showReplay.run();
                }
            }
            return true;
        }
        if (recordForm.isVisible()) {
            MessageRecordings.Request request = recordForm.handleKeyEvent(ke);
            if (request != null) {
                ctx.messageRecordings.start(request);
            }
            return true;
        }
        if (mcpLogPopup.handleKeyEvent(ke)) {
            return true;
        }
        if (aiLogPopup.handleKeyEvent(ke)) {
            return true;
        }
        if (docViewerPopup.isVisible()) {
            boolean wasPicker = docViewerPopup.isPickerVisible();
            docViewerPopup.handleKeyEvent(ke);
            if (!docViewerPopup.isVisible() && docViewerPopup.consumeWantsOptions()) {
                openOptions(docViewerPopup.getCatalogEntryName(), docViewerPopup.getCatalogEntryKind(),
                        docViewerPopup.getCatalogEntryRef());
            } else if (wasPicker && !docViewerPopup.isVisible() && ke.isCancel()) {
                showActionsMenu = true;
            }
            return true;
        }
        if (optionsViewerPopup.isVisible()) {
            optionsViewerPopup.handleKeyEvent(ke);
            if (!optionsViewerPopup.isVisible() && optionsViewerPopup.consumeWantsDoc()) {
                openDocForEntry(optionsViewerPopup.getCurrentName(), optionsViewerPopup.getCurrentKind(),
                        optionsViewerPopup.getCurrentCatalog());
            }
            return true;
        }
        if (infraBrowserPopup.isVisible()) {
            infraBrowserPopup.handleKeyEvent(ke);
            if (!infraBrowserPopup.isVisible() && ke.isCancel()) {
                showActionsMenu = true;
            }
            return true;
        }
        if (runOptionsForm.isVisible()) {
            if (ke.isCancel()) {
                runOptionsForm.close();
                if (pendingPhantomRun != null) {
                    // opened from the screen with the project, which is what shows again
                    pendingPhantomRun = null;
                } else if (folderInputPopup.getSelectedFolder() != null) {
                    folderInputPopup.showInput();
                } else if (!showActionsMenu) {
                    exampleBrowserPopup.open();
                }
            } else if (ke.isConfirm()) {
                String error = runOptionsForm.validate();
                if (error != null) {
                    runOptionsForm.setError(error);
                } else if (runOptionsForm.isTestMode()) {
                    launchCitrusTests();
                } else if (pendingPhantomRun != null) {
                    launchFromPhantom();
                } else if (folderInputPopup.getSelectedFolder() != null) {
                    launchFromFolder();
                } else {
                    launchWithName();
                }
            } else {
                runOptionsForm.handleKeyEvent(ke);
            }
            return true;
        }
        if (folderInputPopup.isVisible()) {
            folderInputPopup.handleKeyEvent(ke);
            if (!folderInputPopup.isVisible() && ke.isCancel()) {
                showActionsMenu = true;
            }
            return true;
        }
        if (exampleBrowserPopup.isVisible()) {
            exampleBrowserPopup.handleKeyEvent(ke);
            if (!exampleBrowserPopup.isVisible() && ke.isCancel()) {
                showActionsMenu = true;
            }
            return true;
        }
        if (recipeBrowserPopup.isVisible()) {
            recipeBrowserPopup.handleKeyEvent(ke);
            if (!recipeBrowserPopup.isVisible() && ke.isCancel()) {
                showActionsMenu = true;
            }
            return true;
        }
        if (captionOverlay.isInlineMode()) {
            return captionOverlay.handleKeyEvent(ke);
        }
        if (stopAllPopup.handleKeyEvent(ke)) {
            checkStopAllNotification();
            return true;
        }
        if (doctorPopup.handleKeyEvent(ke)) {
            return true;
        }
        if (themePopup.handleKeyEvent(ke)) {
            return true;
        }
        if (gotoTabPopup.isVisible()) {
            boolean wasVisible = gotoTabPopup.isVisible();
            gotoTabPopup.handleKeyEvent(ke);
            if (wasVisible && !gotoTabPopup.isVisible() && ke.isCancel()) {
                showActionsMenu = true;
            }
            return true;
        }
        if (settingsPopup.isVisible()) {
            settingsPopup.handleKeyEvent(ke);
            if (!settingsPopup.isVisible() && ke.isCancel()) {
                showActionsMenu = true;
            }
            return true;
        }
        return false;
    }

    /**
     * Keys while the actions menu itself is open: cancel/back, navigation, submenu entry and action execution.
     */
    private boolean handleMenuKeys(KeyEvent ke) {
        if (ke.isCancel()) {
            if (currentSubmenu != null) {
                currentSubmenu = null;
                actionsMenuState.select(savedMainSelection);
            } else {
                showActionsMenu = false;
            }
        } else if (ke.isUp()) {
            navigateActionsMenu(-1);
        } else if (ke.isDown()) {
            navigateActionsMenu(1);
        } else if (ke.isPageUp() || ke.isKey(KeyCode.PAGE_UP)) {
            navigateActionsMenuToSection(-1);
        } else if (ke.isPageDown() || ke.isKey(KeyCode.PAGE_DOWN)) {
            navigateActionsMenuToSection(1);
        } else if (ke.isHome() || ke.isKey(KeyCode.HOME)) {
            actionsMenuState.select(0);
            if (isDividerIndex(0)) {
                navigateActionsMenu(1);
            }
        } else if (ke.isEnd() || ke.isKey(KeyCode.END)) {
            int last = visualActionCount() - 1;
            actionsMenuState.select(last);
            if (isDividerIndex(last)) {
                navigateActionsMenu(-1);
            }
        } else if (ke.isConfirm()) {
            handleMenuConfirm();
        }
        return true;
    }

    private void handleMenuConfirm() {
        Integer sel = actionsMenuState.selected();
        if (sel != null) {
            Action action = resolveAction(sel);
            if (action == null) {
                // divider selected, ignore
            } else if (action == Action.BACK) {
                currentSubmenu = null;
                actionsMenuState.select(savedMainSelection);
            } else if (action == Action.THEMES_SUBMENU) {
                showActionsMenu = false;
                themePopup.open();
            } else if (action == Action.SCREEN_SUBMENU) {
                savedMainSelection = sel;
                currentSubmenu = "screen";
                actionsMenuState.select(0);
            } else if (action == Action.MCP_SUBMENU) {
                savedMainSelection = sel;
                currentSubmenu = "mcp";
                actionsMenuState.select(0);
            } else if (action == Action.GOTO_TAB) {
                showActionsMenu = false;
                gotoTabPopup.open();
            } else if (action == Action.SETTINGS) {
                showActionsMenu = false;
                settingsPopup.open();
            } else if (action == Action.SWITCH_INTEGRATION) {
                if (hasMultipleIntegrations()) {
                    showActionsMenu = false;
                    if (switchIntegrationAction != null) {
                        switchIntegrationAction.run();
                    }
                }
            } else if (action == Action.SHELL) {
                showActionsMenu = false;
                if (openShellAction != null) {
                    openShellAction.run();
                }
            } else if (action == Action.RUN_EXAMPLE) {
                showActionsMenu = false;
                exampleBrowserPopup.open();
            } else if (action == Action.BROWSE_RECIPES) {
                showActionsMenu = false;
                openRecipeBrowser();
            } else if (action == Action.OPEN_PROJECT) {
                showActionsMenu = false;
                folderInputPopup.open();
            } else if (action == Action.SCREENSHOT) {
                showActionsMenu = false;
                screenshotAction.run();
            } else if (action == Action.SHOW_KEYSTROKES) {
                showActionsMenu = false;
                toggleKeystrokes.run();
            } else if (action == Action.TAPE_RECORDING) {
                showActionsMenu = false;
                toggleTapeRecording.run();
            } else if (action == Action.TAPE_INSTRUCTIONS) {
                showActionsMenu = false;
                openTapeInstructions();
            } else if (action == Action.BROWSE_FILES) {
                if (ctx != null && ctx.selectedPid != null && !ctx.isInfraSelected()) {
                    showActionsMenu = false;
                    if (browseFilesAction != null) {
                        browseFilesAction.run();
                    }
                }
            } else if (action == Action.QUIT) {
                showActionsMenu = false;
                if (quitAction != null) {
                    quitAction.run();
                }
            } else if (action == Action.DOCTOR) {
                showActionsMenu = false;
                doctorPopup.open();
            } else if (action == Action.RUN_INFRA) {
                showActionsMenu = false;
                infraBrowserPopup.open();
            } else if (action == Action.AI_PROMPT) {
                showActionsMenu = false;
                if (openAiPromptAction != null) {
                    openAiPromptAction.run();
                }
            } else if (action == Action.SETUP_AI) {
                showActionsMenu = false;
                openSetupAI();
            } else if (action == Action.MCP_INFO) {
                showActionsMenu = false;
                openMcpInfo();
            } else if (action == Action.MCP_LOG) {
                showActionsMenu = false;
                openMcpLog();
            } else if (action == Action.AI_LOG) {
                showActionsMenu = false;
                openAiLog();
            } else if (action == Action.SEND_MESSAGE) {
                if (ctx != null && ctx.selectedPid != null && !ctx.isInfraSelected()) {
                    showActionsMenu = false;
                    openSendMessage();
                }
            } else if (action == Action.REPLAY_MESSAGES) {
                if (ctx != null && ctx.selectedPid != null && !ctx.isInfraSelected()) {
                    showActionsMenu = false;
                    openReplay(null);
                }
            } else if (action == Action.RESET_STATS) {
                showActionsMenu = false;
                if (resetStatsAction != null) {
                    resetStatsAction.run();
                }
            } else if (action == Action.RESET_SCREEN) {
                showActionsMenu = false;
                if (resetScreenAction != null) {
                    resetScreenAction.run();
                }
            } else if (action == Action.NEXT_THEME) {
                Theme.toggle();
                refreshTheme();
                showActionsMenu = false;
            } else if (action == Action.CAPTION) {
                showActionsMenu = false;
                captionOverlay.openInline();
            } else if (action == Action.CAMEL_ANIMATION) {
                showActionsMenu = false;
                if (camelAnimationAction != null) {
                    camelAnimationAction.run();
                }
            }
        }
    }

    // ---- Mouse handling ----

    /**
     * Handles a mouse event while an Actions sub-popup is open. The Actions menu and the doc picker (both single-line
     * lists) accept clicks: a click on an entry selects it and activates it via a synthetic Enter (reusing the keyboard
     * activation path), a click outside goes back one level via a synthetic Esc, and the wheel moves the highlight.
     * Every other sub-popup stays modal for the mouse (events are consumed but not acted on). Returns {@code false}
     * only when no Actions popup is open, so the caller can fall back to its normal routing.
     */
    boolean handleMouseEvent(MouseEvent me) {
        if (!isVisible()) {
            return false;
        }
        if (themePopup.isVisible()) {
            return themePopup.handleMouseEvent(me);
        }
        if (gotoTabPopup.isVisible()) {
            return gotoTabPopup.handleMouseEvent(me);
        }
        if (showActionsMenu) {
            return handleListPopupMouse(me, actionsMenuRect, actionsMenuState, visualActionCount(), this::isDividerIndex);
        }
        if (exampleBrowserPopup.isVisible()) {
            return exampleBrowserPopup.handleMouseEvent(me);
        }
        if (recipeBrowserPopup.isVisible()) {
            return recipeBrowserPopup.handleMouseEvent(me);
        }
        if (infraBrowserPopup.isBrowserVisible()) {
            return infraBrowserPopup.handleMouseEvent(me);
        }
        if (docViewerPopup.isPickerVisible() && docViewerPopup.getPickerIntegrations() != null) {
            return handleListPopupMouse(me, docViewerPopup.getPickerRect(), docViewerPopup.getPickerState(),
                    docViewerPopup.getPickerIntegrations().size(), i -> false);
        }
        if (docViewerPopup.isVisible()) {
            return docViewerPopup.handleMouseEvent(me);
        }
        if (optionsViewerPopup.isVisible()) {
            return optionsViewerPopup.handleMouseEvent(me);
        }
        if (folderInputPopup.isVisible()) {
            return folderInputPopup.handleMouseEvent(me);
        }
        if (replayForm.isVisible()) {
            return replayForm.handleMouseEvent(me);
        }
        // Other sub-popups (forms, viewers) stay modal: consume the event without acting on it.
        return true;
    }

    private boolean handleListPopupMouse(MouseEvent me, Rect rect, ListState state, int itemCount, IntPredicate separator) {
        if (me.kind() == MouseEventKind.SCROLL_UP) {
            handleKeyEvent(KeyEvent.ofKey(KeyCode.UP));
            return true;
        }
        if (me.kind() == MouseEventKind.SCROLL_DOWN) {
            handleKeyEvent(KeyEvent.ofKey(KeyCode.DOWN));
            return true;
        }
        if (me.isClick()) {
            if (rect != null && rect.contains(me.x(), me.y())) {
                int idx = listItemAt(rect, state.offset(), itemCount, me.x(), me.y());
                if (idx >= 0 && !separator.test(idx)) {
                    state.select(idx);
                    handleKeyEvent(KeyEvent.ofKey(KeyCode.ENTER));
                }
                // A click on the border or a divider inside the popup is consumed without acting.
                return true;
            }
            // A click outside the popup dismisses it (one level back), mirroring Esc.
            handleKeyEvent(KeyEvent.ofKey(KeyCode.ESCAPE));
            return true;
        }
        // Consume any other mouse event so the popup stays modal.
        return true;
    }

    /**
     * Returns the index of the single-line list entry at {@code (mouseX, mouseY)} for a bordered list popup, or
     * {@code -1} when the click is on the border, outside the popup, or past the last entry. {@code offset} is the
     * index of the first visible entry (from {@code ListState.offset()}) for scrolled lists.
     */
    static int listItemAt(Rect popup, int offset, int itemCount, int mouseX, int mouseY) {
        return TuiHelper.listItemAt(popup, offset, itemCount, mouseX, mouseY);
    }

    void render(Frame frame, Rect area) {
        if (themePopup.isVisible()) {
            themePopup.render(frame, area);
        }
        if (gotoTabPopup.isVisible()) {
            gotoTabPopup.render(frame, area);
        }
        if (settingsPopup.isVisible()) {
            settingsPopup.render(frame, area);
        }
        if (showActionsMenu) {
            renderActionsMenu(frame, area);
        }
        if (infraBrowserPopup.isVisible()) {
            infraBrowserPopup.render(frame, area);
        }
        if (folderInputPopup.isVisible()) {
            folderInputPopup.render(frame, area);
        }
        if (exampleBrowserPopup.isVisible()) {
            exampleBrowserPopup.render(frame, area);
        }
        if (recipeBrowserPopup.isVisible()) {
            recipeBrowserPopup.render(frame, area);
        }
        if (runOptionsForm.isVisible()) {
            runOptionsForm.render(frame, area);
        }
        if (docViewerPopup.isVisible()) {
            docViewerPopup.render(frame, area);
        }
        if (optionsViewerPopup.isVisible()) {
            optionsViewerPopup.render(frame, area);
        }
        if (mcpLogPopup.isVisible()) {
            mcpLogPopup.render(frame, area);
        }
        if (aiLogPopup.isVisible()) {
            aiLogPopup.render(frame, area);
        }
        if (doctorPopup.isVisible()) {
            doctorPopup.render(frame, area);
        }
        if (stopAllPopup.isVisible()) {
            stopAllPopup.render(frame, area);
        }
        if (sendMessagePopup.isVisible()) {
            sendMessagePopup.render(frame, area);
        }
        if (replayForm.isVisible()) {
            replayForm.render(frame, area);
        }
        if (recordForm.isVisible()) {
            recordForm.render(frame, area);
        }
        if (captionOverlay.isInlineMode()) {
            captionOverlay.render(frame, area);
        }
    }

    void renderFooter(List<Span> spans) {
        if (sendMessagePopup.isVisible()) {
            sendMessagePopup.renderFooter(spans);
            return;
        }
        if (replayForm.isVisible()) {
            replayForm.renderFooter(spans);
            return;
        }
        if (recordForm.isVisible()) {
            recordForm.renderFooter(spans);
            return;
        }
        if (captionOverlay.isInlineMode()) {
            captionOverlay.renderFooter(spans);
            return;
        }
        if (stopAllPopup.isVisible()) {
            stopAllPopup.renderFooter(spans);
            return;
        }
        if (doctorPopup.isVisible()) {
            doctorPopup.renderFooter(spans);
            return;
        }
        if (aiLogPopup.isVisible()) {
            aiLogPopup.renderFooter(spans);
            return;
        }
        if (mcpLogPopup.isVisible()) {
            mcpLogPopup.renderFooter(spans);
            return;
        }
        if (docViewerPopup.isVisible()) {
            docViewerPopup.renderFooter(spans);
            return;
        }
        if (optionsViewerPopup.isVisible()) {
            optionsViewerPopup.renderFooter(spans);
            return;
        }
        if (runOptionsForm.isVisible()) {
            runOptionsForm.renderFooter(spans);
            return;
        }
        if (folderInputPopup.isVisible()) {
            folderInputPopup.renderFooter(spans);
            return;
        }
        if (infraBrowserPopup.isVisible()) {
            infraBrowserPopup.renderFooter(spans);
            return;
        }
        if (exampleBrowserPopup.isVisible()) {
            exampleBrowserPopup.renderFooter(spans);
            return;
        }
        if (recipeBrowserPopup.isVisible()) {
            hint(spans, "type", "filter");
            hint(spans, "Enter", "preview");
            hint(spans, "F6", "save YAML");
            hint(spans, "F7", "run route");
            hintLast(spans, "Esc", "back");
            return;
        }
        if (themePopup.isVisible()) {
            themePopup.renderFooter(spans);
            return;
        }
        if (settingsPopup.isVisible()) {
            settingsPopup.renderFooter(spans);
            return;
        }
        if (gotoTabPopup.isVisible()) {
            hint(spans, "type", "filter");
            hint(spans, "Enter", "go to");
            hintLast(spans, "Esc", "back");
            return;
        }
        if (showActionsMenu) {
            hint(spans, "Enter", "select");
            hintLast(spans, "Esc", currentSubmenu != null ? "back" : "close");
        }
    }

    /** Watches the launches; now is a {@link MonotonicClock} time. */
    void tick(long now) {
        launchManager.tick(now);
    }

    // ---- Rendering ----

    private void renderActionsMenu(Frame frame, Rect area) {
        if ("screen".equals(currentSubmenu)) {
            renderScreenSubmenu(frame, area);
        } else if ("mcp".equals(currentSubmenu)) {
            renderMcpSubmenu(frame, area);
        } else {
            renderMainMenu(frame, area);
        }
    }

    private void renderMainMenu(Frame frame, Rect area) {
        int count = visualActionCount();
        int popupW = 40;
        int popupH = 2 + count;
        int x = area.left() + Math.max(0, (area.width() - popupW) / 2);
        int y = area.top() + 2;
        Rect popup = new Rect(x, y, Math.min(popupW, area.width()), Math.min(popupH, area.height() - 2));
        this.actionsMenuRect = popup;

        frame.renderWidget(Clear.INSTANCE, popup);
        String divider = "  ─────────────────────────────────";
        boolean canSwitch = hasMultipleIntegrations();
        List<ListItem> items = new ArrayList<>();
        // Group 0: Navigation
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.GO_TO, "Go to... (Shift+F2)")));
        items.add(canSwitch
                ? ListItem.from(TuiIcons.menuItem(TuiIcons.SWITCH, "Switch Integration (F3)"))
                : ListItem.from(TuiIcons.menuItem(TuiIcons.SWITCH, "Switch Integration (F3)")).style(Style.EMPTY.dim()));
        items.add(ListItem.from(divider).style(Style.EMPTY.dim()));
        // Group 1: User Actions
        boolean hasSelection = ctx != null && ctx.selectedPid != null && !ctx.isInfraSelected();
        items.add(hasSelection
                ? ListItem.from(TuiIcons.menuItem(TuiIcons.MESSAGE, "Send Message"))
                : ListItem.from(TuiIcons.menuItem(TuiIcons.MESSAGE, "Send Message")).style(Style.EMPTY.dim()));
        items.add(hasSelection
                ? ListItem.from(TuiIcons.menuItem(TuiIcons.TAB_REPLAY, "Replay Messages..."))
                : ListItem.from(TuiIcons.menuItem(TuiIcons.TAB_REPLAY, "Replay Messages...")).style(Style.EMPTY.dim()));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.CAMEL, "Run an Example...")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.README, "Browse Recipes...")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.FOLDER_OPEN, "Open Project...")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.INFRA, "Run Dev/Infra Service...")));
        items.add(hasSelection
                ? ListItem.from(TuiIcons.menuItem(TuiIcons.FOLDER, "Browse Files..."))
                : ListItem.from(TuiIcons.menuItem(TuiIcons.FOLDER, "Browse Files...")).style(Style.EMPTY.dim()));
        items.add(ListItem.from(divider).style(Style.EMPTY.dim()));
        // Group 2: Diagnostics & Screen
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.DOCTOR, "Run Doctor")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.RESET, "Reset Stats")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.COMPUTER, "Screen...")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.SETTINGS, "Settings...")));
        // Group 3: AI (& MCP when enabled)
        items.add(ListItem.from(divider).style(Style.EMPTY.dim()));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.MCP, mcpEnabled ? "AI & MCP..." : "AI...")));
        // Group 4: Shell
        items.add(ListItem.from(divider).style(Style.EMPTY.dim()));
        items.add(ListItem.from("  >_ Shell (F6)"));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.QUIT, "Quit")));
        ListWidget list = ListWidget.builder()
                .items(items.toArray(ListItem[]::new))
                .highlightStyle(Theme.selectionBg())
                .highlightSymbol("")
                .scrollMode(ScrollMode.AUTO_SCROLL)
                .block(Block.builder()
                        .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                        .title(" Actions ")
                        .build())
                .build();
        frame.renderStatefulWidget(list, popup, actionsMenuState);
        TuiHelper.renderListScrollbar(frame, popup, items.size(), actionsMenuState.offset(), menuScrollbarState);
    }

    private void renderScreenSubmenu(Frame frame, Rect area) {
        int count = visualActionCount();
        int popupW = 40;
        int popupH = 2 + count;
        int x = area.left() + Math.max(0, (area.width() - popupW) / 2);
        int y = area.top() + 2;
        Rect popup = new Rect(x, y, Math.min(popupW, area.width()), Math.min(popupH, area.height() - 2));
        this.actionsMenuRect = popup;

        frame.renderWidget(Clear.INSTANCE, popup);
        String divider = "  ─────────────────────────────────";
        String keystrokeLabel = keystrokesEnabled.get()
                ? TuiIcons.menuItem(TuiIcons.KEYSTROKES, "Hide Keystrokes")
                : TuiIcons.menuItem(TuiIcons.KEYSTROKES, "Show Keystrokes");
        String tapeLabel = tapeRecordingActive.get()
                ? TuiIcons.menuItem(TuiIcons.STOP_RECORD, "Stop Tape Recording")
                : TuiIcons.menuItem(TuiIcons.RECORD, "Start Tape Recording");
        List<ListItem> items = new ArrayList<>();
        items.add(ListItem.from("  .."));
        items.add(ListItem.from(divider).style(Style.EMPTY.dim()));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.THEMES, "Themes...")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.SCREENSHOT, "Take Screenshot")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.CLEAN, "Reset Screen")));
        items.add(ListItem.from(divider).style(Style.EMPTY.dim()));
        items.add(ListItem.from(tapeLabel));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.DOCUMENT, "Tape Recording Guide")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.CAPTION, "Caption...")));
        items.add(ListItem.from(keystrokeLabel));
        items.add(ListItem.from(divider).style(Style.EMPTY.dim()));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.CAMEL, "Camel Animation")));
        ListWidget list = ListWidget.builder()
                .items(items.toArray(ListItem[]::new))
                .highlightStyle(Theme.selectionBg())
                .highlightSymbol("")
                .scrollMode(ScrollMode.AUTO_SCROLL)
                .block(Block.builder()
                        .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                        .title(" Screen ")
                        .build())
                .build();
        frame.renderStatefulWidget(list, popup, actionsMenuState);
        TuiHelper.renderListScrollbar(frame, popup, items.size(), actionsMenuState.offset(), menuScrollbarState);
    }

    private void renderMcpSubmenu(Frame frame, Rect area) {
        int count = visualActionCount();
        int popupW = 40;
        int popupH = 2 + count;
        int x = area.left() + Math.max(0, (area.width() - popupW) / 2);
        int y = area.top() + 2;
        Rect popup = new Rect(x, y, Math.min(popupW, area.width()), Math.min(popupH, area.height() - 2));
        this.actionsMenuRect = popup;

        frame.renderWidget(Clear.INSTANCE, popup);
        String divider = "  ─────────────────────────────────";

        List<ListItem> items = new ArrayList<>();
        items.add(ListItem.from("  .."));
        items.add(ListItem.from(divider).style(Style.EMPTY.dim()));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.MCP_BRAIN, "AI Prompt (F8)")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.README, "Setup AI")));
        items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.CAPTION, "AI Log")));
        if (mcpEnabled) {
            items.add(ListItem.from(divider).style(Style.EMPTY.dim()));
            items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.MCP, "MCP Info")));
            items.add(ListItem.from(TuiIcons.menuItem(TuiIcons.MCP_LOG, "MCP Log")));
        }
        String title = mcpEnabled ? " AI & MCP " : " AI ";
        ListWidget list = ListWidget.builder()
                .items(items.toArray(ListItem[]::new))
                .highlightStyle(Theme.selectionBg())
                .highlightSymbol("")
                .scrollMode(ScrollMode.AUTO_SCROLL)
                .block(Block.builder()
                        .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                        .title(title)
                        .build())
                .build();
        frame.renderStatefulWidget(list, popup, actionsMenuState);
        TuiHelper.renderListScrollbar(frame, popup, items.size(), actionsMenuState.offset(), menuScrollbarState);
    }

    private boolean hasMultipleIntegrations() {
        List<IntegrationInfo> ints = integrations.get();
        return ints != null && ints.stream().filter(i -> !i.vanishing && i.pid != null).count() > 1;
    }

    void openDoc(IntegrationInfo info) {
        showActionsMenu = false;
        String error = docViewerPopup.openDoc(info);
        if (error != null) {
            setNotification(error, true);
        }
    }

    void openMarkdown(String title, String markdown) {
        showActionsMenu = false;
        docViewerPopup.openMarkdown(title, markdown);
    }

    void openMarkdownAt(String title, String markdown, String heading) {
        showActionsMenu = false;
        docViewerPopup.openMarkdownAt(title, markdown, heading);
    }

    void openOptions(String name, String kind, org.apache.camel.catalog.CamelCatalog catalog) {
        showActionsMenu = false;
        optionsViewerPopup.open(name, kind, catalog);
    }

    void openCatalogDoc(String name, String kind, org.apache.camel.catalog.CamelCatalog catalog) {
        showActionsMenu = false;
        openDocForEntry(name, kind, catalog);
    }

    void openStopAll() {
        stopAllPopup.setConfirmActions(ctx != null && ctx.confirmFirst());
        stopAllPopup.setUnattended(ctx != null && ctx.tapeDriven.getAsBoolean());
        stopAllPopup.open();
        checkStopAllNotification();
    }

    /** Whether the Stop All dialog asks what to stop. */
    boolean isStopAllVisible() {
        return stopAllPopup.isVisible();
    }

    boolean hasRunningProcesses() {
        return stopAllPopup.hasBothGroups()
                || integrations.get().stream().anyMatch(i -> !i.vanishing && !i.phantom)
                || infraServices.get().stream().anyMatch(i -> !i.vanishing);
    }

    private void openDocForEntry(String name, String kind, org.apache.camel.catalog.CamelCatalog catalog) {
        if (catalog == null) {
            return;
        }
        String docName = switch (kind) {
            case "component" -> name + "-component";
            case "dataformat" -> name + "-dataformat";
            case "language" -> name + "-language";
            case "eip" -> name + "-eip";
            default -> name;
        };
        String adoc = catalog.asciiDoc(docName);
        if (adoc != null) {
            String md = DocHelper.asciidocToMarkdown(adoc);
            docViewerPopup.openCatalogDoc(name, md, name, kind, catalog);
        }
    }

    private void setNotification(String msg, boolean error) {
        if (notificationCallback != null) {
            notificationCallback.accept(msg, error);
        }
    }

    private void checkStopAllNotification() {
        String msg = stopAllPopup.consumeNotification();
        if (msg != null) {
            setNotification(msg, false);
        }
    }

    private void openSendMessage() {
        if (ctx == null) {
            return;
        }
        String pid = ctx.selectedPid;
        if (pid == null) {
            List<IntegrationInfo> ints = integrations.get();
            List<IntegrationInfo> alive = ints.stream().filter(i -> !i.vanishing && i.pid != null).toList();
            if (alive.size() == 1) {
                pid = alive.get(0).pid;
            }
        }
        if (pid == null) {
            setNotification("Select an integration first", true);
            return;
        }
        IntegrationInfo info = findIntegration(pid);
        if (info == null || info.routes.isEmpty()) {
            setNotification("No routes available", true);
            return;
        }
        sendMessagePopup.open(ctx, pid, info.name, info.routes, preSelectedRouteId, info.directory, info.httpServer);
        preSelectedRouteId = null;
    }

    /**
     * Opens the form of a replay: for the selected integration, or with what was replayed, for the integration it was
     * replayed to, which has another pid when it was started again.
     */
    private void openReplay(MessageReplays.Request replayed) {
        IntegrationInfo info = replayed == null ? findIntegration(ctx.selectedPid) : findIntegration(replayed.pid());
        if (info == null && replayed != null) {
            info = integrations.get().stream()
                    .filter(i -> !i.vanishing && replayed.name().equals(i.name)).findFirst().orElse(null);
        }
        if (info == null || info.routes.isEmpty()) {
            setNotification(info == null && replayed != null ? replayed.name() + " is not running" : "No routes available",
                    true);
            return;
        }
        MessageRecordings.Request recorded = ctx.messageRecordings.takeRecorded();
        if (recorded != null) {
            replayForm.recorded(recorded);
        }
        if (replayed == null) {
            replayForm.open(info, preSelectedRouteId);
        } else {
            replayForm.open(info, replayed);
        }
        preSelectedRouteId = null;
    }

    /** Opens the form of a recording for the selected integration, or stops the recording that runs. */
    private void recordMessages(String routeId) {
        if (ctx.messageRecordings.running() != null) {
            ctx.messageRecordings.stop();
            return;
        }
        IntegrationInfo info = ctx.selectedPid != null ? findIntegration(ctx.selectedPid) : null;
        if (info == null || info.phantom || info.routes.isEmpty()) {
            setNotification(info != null && info.phantom ? info.name + " is not running" : "No routes available", true);
            return;
        }
        recordForm.open(info, routeId);
    }

    private IntegrationInfo findIntegration(String pid) {
        for (IntegrationInfo i : integrations.get()) {
            if (pid.equals(i.pid)) {
                return i;
            }
        }
        return null;
    }

    private void openTapeInstructions() {
        docViewerPopup.openTapeInstructions();
    }

    private void openSetupAI() {
        docViewerPopup.openSetupAI();
    }

    private void openMcpInfo() {
        docViewerPopup.openMcpInfo();
    }

    private void openMcpLog() {
        mcpLogPopup.open();
    }

    private void openAiLog() {
        aiLogPopup.open();
    }

    // ---- Folder Input ----

    private void launchFromFolder() {
        String displayName = runOptionsForm.name();
        if (displayName.isEmpty()) {
            String folder = folderInputPopup.getSelectedFolder();
            displayName = folder != null ? Path.of(folder).getFileName().toString() : "folder";
        }
        List<String> extraArgs = runOptionsForm.buildArgs();
        boolean jaegerExport = runOptionsForm.isJaegerExport();
        runOptionsForm.close();
        folderInputPopup.launchFolder(displayName, extraArgs, jaegerExport);
    }

    void openRunOptionsForPhantom(IntegrationInfo phantom) {
        pendingPhantomRun = phantom;
        String displayName = phantom.name != null ? phantom.name : "project";
        boolean isMaven = phantom.projectType != null;
        if (isMaven) {
            int lockedRuntime = switch (phantom.projectType) {
                case "spring-boot" -> 1;
                case "quarkus" -> 2;
                default -> 0;
            };
            runOptionsForm.open(displayName, displayName, false, false, lockedRuntime);
        } else {
            runOptionsForm.open(displayName, displayName, false, true);
        }
        if (phantom.sourceDir != null) {
            runOptionsForm.setChaosScenarios(RunOptionsForm.chaosScenarios(Path.of(phantom.sourceDir)));
            runOptionsForm.setRecordings(RunOptionsForm.recordings(Path.of(phantom.sourceDir)));
            runOptionsForm.setCitrusTests(RunOptionsForm.citrusTests(Path.of(phantom.sourceDir)));
        }
    }

    /**
     * Runs the Citrus tests picked in the run options form, in the folder of the project, the folder, or a folder of
     * its own with the files of the example. A test starts the integration itself; the Tests screen has the outcome.
     */
    private void launchCitrusTests() {
        List<String> tests = runOptionsForm.testsToRun();
        runOptionsForm.close();
        IntegrationInfo phantom = pendingPhantomRun;
        pendingPhantomRun = null;
        if (ctx == null || tests.isEmpty()) {
            return;
        }
        // the tests run one at a time: these wait for the one that runs
        boolean waits = ctx.citrusTestRuns.isBusy();
        String folder = folderInputPopup.getSelectedFolder();
        if (phantom != null && phantom.sourceDir != null) {
            Path dir = Path.of(phantom.sourceDir);
            ctx.citrusTestRuns.run(phantom.name != null ? phantom.name : dir.getFileName().toString(), tests, () -> dir);
        } else if (folder != null) {
            folderInputPopup.clearSelection();
            Path dir = Path.of(folder);
            ctx.citrusTestRuns.run(dir.getFileName().toString(), tests, () -> dir);
        } else {
            JsonObject example = exampleBrowserPopup.getSelectedExample();
            if (example == null) {
                return;
            }
            String name = TuiHelper.stripCategory(example.getStringOrDefault("name", ""));
            ctx.citrusTestRuns.run(name, tests, () -> LaunchManager.exampleFolder(example));
        }
        if (waits) {
            setNotification("Queued " + (tests.size() == 1 ? "1 Citrus test" : tests.size() + " Citrus tests")
                            + " after the test that runs: see More " + TuiIcons.KEY_RIGHT + " Tests",
                    false);
        }
    }

    private void launchFromPhantom() {
        IntegrationInfo phantom = pendingPhantomRun;
        pendingPhantomRun = null;
        if (phantom == null) {
            return;
        }
        String displayName = runOptionsForm.name();
        if (displayName.isEmpty()) {
            displayName = phantom.name != null ? phantom.name : "project";
        }
        List<String> extraArgs = runOptionsForm.buildArgs();
        runOptionsForm.close();

        // the project stays listed (Starting) until its app shows up and stands in for it
        phantom.startingSince = MonotonicClock.millis();

        // the app is found by the process it runs in: a folder runs from elsewhere, and reports another directory
        phantom.launchedProcess = phantom.projectType != null
                ? launchManager.launchMavenProject(phantom.sourceDir, phantom.projectType, displayName, extraArgs)
                : launchManager.launchCamelRun(phantom.sourceDir, displayName, extraArgs);
    }

    // ---- Name Input ----

    private void openExampleNameInput() {
        JsonObject example = exampleBrowserPopup.getSelectedExample();
        if (example == null) {
            return;
        }
        String baseName = TuiHelper.stripCategory(example.getStringOrDefault("name", ""));
        String autoName = generateUniqueName(baseName);
        runOptionsForm.open(autoName, baseName, ExampleHelper.isBundled(example));
        // the example runs in a folder of its own, with its files: --chaos=test/chaos/<name>.chaos
        runOptionsForm.setChaosScenarios(RunOptionsForm.chaosScenarios(ExampleHelper.getFiles(example)));
        runOptionsForm.setCitrusTests(RunOptionsForm.citrusTests(ExampleHelper.getTestFiles(example)));
    }

    private String generateUniqueName(String baseName) {
        Set<String> names = runningNames.get();
        if (!names.contains(baseName)) {
            return baseName;
        }
        for (int i = 2;; i++) {
            String candidate = baseName + i;
            if (!names.contains(candidate)) {
                return candidate;
            }
        }
    }

    private void launchWithName() {
        JsonObject example = exampleBrowserPopup.getSelectedExample();
        if (example == null) {
            return;
        }
        String exampleName = example.getStringOrDefault("name", "");
        String displayName = runOptionsForm.name();
        if (displayName.isEmpty()) {
            displayName = TuiHelper.stripCategory(exampleName);
        }
        List<String> extraArgs = runOptionsForm.buildArgs();
        boolean stub = runOptionsForm.isStubMode();
        boolean jaegerExport = runOptionsForm.isJaegerExport();
        runOptionsForm.close();

        if (!stub) {
            List<String> missing = launchManager.findMissingInfraServices(example);
            if (jaegerExport && !launchManager.isJaegerRunning()) {
                missing = new ArrayList<>(missing);
                missing.add("jaeger");
            }
            if (!missing.isEmpty()) {
                if (!LaunchManager.isContainerRuntimeAvailable()) {
                    setNotification("Docker/Podman required for infra services. Run Doctor for details", true);
                    return;
                }
                exampleBrowserPopup.startMissingInfraAndDefer(
                        missing, exampleName, displayName, extraArgs, infraBrowserPopup::clearCatalog);
                return;
            }
        }

        exampleBrowserPopup.doLaunch(exampleName, displayName, extraArgs);
    }

    private void showFailureLog(String name, Path logFile) {
        if (ctx != null) {
            // an opened project whose run failed is Stopped again
            for (IntegrationInfo project : ctx.phantomIntegrations) {
                if (project.startingSince > 0 && name != null && name.equalsIgnoreCase(project.name)) {
                    project.startingSince = 0;
                }
            }
        }
        if (!docViewerPopup.hasFailureContent(logFile)) {
            setNotification("Failed: " + name + " (no output)", true);
            return;
        }
        docViewerPopup.showFailureLog(name, logFile, ctx != null ? ctx.data.get() : List.of());
    }

    /**
     * Maps an F2 menu label (as {@link #getActionLabels()} lists it) to its action. Trailing "..." and shortcut hints
     * such as "(F3)" are ignored, as is case, so "run doctor", "Run Doctor" and "Screen..." all resolve. Submenu
     * entries and the ".." back entry have no action of their own and resolve to null.
     */
    static Action actionForLabel(String label) {
        if (label == null) {
            return null;
        }
        String key = label.strip().toLowerCase(Locale.ROOT)
                .replaceAll("\\s*\\(.*\\)$", "")
                .replaceAll("\\.+$", "")
                .strip();
        return switch (key) {
            case "go to" -> Action.GOTO_TAB;
            case "switch integration" -> Action.SWITCH_INTEGRATION;
            case "send message" -> Action.SEND_MESSAGE;
            case "replay messages" -> Action.REPLAY_MESSAGES;
            case "run an example", "run example" -> Action.RUN_EXAMPLE;
            case "browse recipes", "browse pattern recipes" -> Action.BROWSE_RECIPES;
            case "open project" -> Action.OPEN_PROJECT;
            case "run dev/infra service", "run infra service", "run infra" -> Action.RUN_INFRA;
            case "browse files" -> Action.BROWSE_FILES;
            case "run doctor" -> Action.DOCTOR;
            case "reset stats" -> Action.RESET_STATS;
            case "settings" -> Action.SETTINGS;
            case "shell" -> Action.SHELL;
            case "quit", "exit" -> Action.QUIT;
            case "take screenshot" -> Action.SCREENSHOT;
            case "reset screen" -> Action.RESET_SCREEN;
            case "start tape recording", "stop tape recording" -> Action.TAPE_RECORDING;
            case "tape recording guide" -> Action.TAPE_INSTRUCTIONS;
            case "caption" -> Action.CAPTION;
            case "show keystrokes", "hide keystrokes" -> Action.SHOW_KEYSTROKES;
            case "camel animation" -> Action.CAMEL_ANIMATION;
            case "ai prompt" -> Action.AI_PROMPT;
            case "setup ai" -> Action.SETUP_AI;
            case "ai log" -> Action.AI_LOG;
            case "mcp info" -> Action.MCP_INFO;
            case "mcp log" -> Action.MCP_LOG;
            default -> null;
        };
    }

    /**
     * Executes an action given as a kebab-case name ({@code reset-stats}) or as an F2 menu label ({@code Run Doctor}).
     */
    boolean executeActionByName(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        String normalized = name.strip().replace("-", "_").toUpperCase(Locale.ROOT);
        if ("TOGGLE_THEME".equals(normalized)) {
            // the earlier name: it never toggled between two, it steps through all themes
            normalized = "NEXT_THEME";
        }
        Action action;
        try {
            action = Action.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            action = actionForLabel(name);
        }
        if (action == null) {
            return false;
        }
        switch (action) {
            case RESET_STATS -> {
                if (resetStatsAction != null) {
                    resetStatsAction.run();
                }
            }
            case RESET_SCREEN -> {
                if (resetScreenAction != null) {
                    resetScreenAction.run();
                }
            }
            case NEXT_THEME -> {
                Theme.toggle();
                refreshTheme();
            }
            case SCREENSHOT -> {
                // the screen as it is shown, with an open menu or popup (for docs): nothing is closed first
                screenshotAction.run();
                return true;
            }
            case SHOW_KEYSTROKES -> toggleKeystrokes.run();
            case TAPE_RECORDING -> toggleTapeRecording.run();
            case DOCTOR -> doctorPopup.open();
            case CAPTION -> captionOverlay.openInline();
            case SETUP_AI -> openSetupAI();
            case MCP_INFO -> openMcpInfo();
            case MCP_LOG -> openMcpLog();
            case AI_LOG -> openAiLog();
            case AI_PROMPT -> {
                if (openAiPromptAction != null) {
                    openAiPromptAction.run();
                }
            }
            case CAMEL_ANIMATION -> {
                if (camelAnimationAction != null) {
                    camelAnimationAction.run();
                }
            }
            // menu entries that open a popup or view, mirroring what Enter does on them
            case GOTO_TAB -> gotoTabPopup.open();
            case SETTINGS -> settingsPopup.open();
            case RUN_EXAMPLE -> exampleBrowserPopup.open();
            case BROWSE_RECIPES -> openRecipeBrowser();
            case OPEN_PROJECT -> folderInputPopup.open();
            case RUN_INFRA -> infraBrowserPopup.open();
            case TAPE_INSTRUCTIONS -> openTapeInstructions();
            case SEND_MESSAGE -> {
                if (ctx == null || ctx.selectedPid == null || ctx.isInfraSelected()) {
                    return false;
                }
                openSendMessage();
            }
            case REPLAY_MESSAGES -> {
                if (ctx == null || ctx.selectedPid == null || ctx.isInfraSelected()) {
                    return false;
                }
                openReplay(null);
            }
            case BROWSE_FILES -> {
                if (ctx == null || ctx.selectedPid == null || ctx.isInfraSelected() || browseFilesAction == null) {
                    return false;
                }
                browseFilesAction.run();
            }
            case SWITCH_INTEGRATION -> {
                if (!hasMultipleIntegrations() || switchIntegrationAction == null) {
                    return false;
                }
                switchIntegrationAction.run();
            }
            case SHELL -> {
                if (openShellAction == null) {
                    return false;
                }
                openShellAction.run();
            }
            case QUIT -> {
                if (quitAction == null) {
                    return false;
                }
                quitAction.run();
            }
            default -> {
                return false;
            }
        }
        showActionsMenu = false;
        return true;
    }

    TabRegistry.TabEntry consumePendingGotoEntry() {
        return gotoTabPopup.consumePendingEntry();
    }

    private void refreshTheme() {
        if (themeRefreshAction != null) {
            themeRefreshAction.run();
        }
    }

}
