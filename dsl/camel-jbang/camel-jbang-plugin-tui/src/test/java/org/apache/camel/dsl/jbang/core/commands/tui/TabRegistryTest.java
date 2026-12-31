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

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import dev.tamboui.text.CharWidth;
import dev.tamboui.widgets.input.TextAreaState;
import dev.tamboui.widgets.input.TextInputState;
import dev.tamboui.widgets.tabs.TabsState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link TabRegistry} constants, tab index mapping, and the {@link TabRegistry.MoreTab} records that are the
 * single source of truth for the More submenu (icon, name, mnemonic label, tab instance).
 */
class TabRegistryTest {

    private final TabsState tabsState = new TabsState(TabRegistry.TAB_OVERVIEW);
    private TabRegistry registry;
    private DataRefreshService dataService;

    @BeforeEach
    void setUp() {
        AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(List.of());
        AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(List.of());
        MonitorContext ctx = new MonitorContext(data, infraData);
        dataService = new DataRefreshService(
                "test",
                new DataRefreshService.RefreshContext() {
                    @Override
                    public int selectedTab() {
                        return 0;
                    }

                    @Override
                    public boolean isSwitchPopupVisible() {
                        return false;
                    }

                    @Override
                    public String getPendingAutoSelect() {
                        return null;
                    }

                    @Override
                    public void clearPendingAutoSelect() {
                    }

                    @Override
                    public void onInfraAutoSelected(int tableIndex, String pid) {
                    }

                    @Override
                    public boolean isInfraSelected() {
                        return false;
                    }
                },
                Path::of, Path::of);
        registry = new TabRegistry(tabsState);
        registry.initTabs(ctx, dataService, () -> {
        });
    }

    @Test
    void availableWhenHidesATabEvenWithoutASelectedIntegration() {
        MonitorTab tab = registry.moreTabs().get(0).tab();
        TabRegistry.MoreTab hidden = new TabRegistry.MoreTab(
                "🦙", "Probe", "&Probe", tab, "AI", List.of(), null, () -> false);
        TabRegistry.MoreTab shown = new TabRegistry.MoreTab(
                "🦙", "Probe", "&Probe", tab, "AI", List.of(), null, () -> true);
        IntegrationInfo info = new IntegrationInfo();

        assertFalse(TabRegistry.isMoreTabActive(hidden, null));
        assertFalse(TabRegistry.isMoreTabActive(hidden, info));
        assertTrue(TabRegistry.isMoreTabActive(shown, null));
        assertTrue(TabRegistry.isMoreTabActive(shown, info));
    }

    @Test
    void theTabOnScreenIsShownAgainWhenAnotherIntegrationIsSelected() {
        // the application was started after the terminal UI: the key selects it, and then the tabs are told
        registry.diagramTab().onTabSelected();
        tabsState.select(TabRegistry.TAB_DIAGRAM);
        assertTrue(registry.diagramTab().isShowDiagram());

        registry.resetIntegrationTabState(dataService, new FilesBrowser());
        assertTrue(registry.diagramTab().isShowDiagram());

        // not on screen: it is loaded when it is opened
        tabsState.select(TabRegistry.TAB_OVERVIEW);
        registry.resetIntegrationTabState(dataService, new FilesBrowser());
        assertFalse(registry.diagramTab().isShowDiagram());
    }

    @Test
    void aLoadOfTheIntegrationBeforeDoesNotBlockTheNext() {
        DiagramSupport diagram = new DiagramSupport();
        assertTrue(diagram.beginLoad());
        diagram.reset();
        assertTrue(diagram.beginLoad());
    }

    @Test
    void theTestsTabIsKnownAsSelectedSoAnOpenedProjectCanShowIt() {
        registry.setCallbacks(new TabRegistry.TabCallbacks() {
            @Override
            public void openMorePopup() {
            }

            @Override
            public void closeMorePopup() {
            }

            @Override
            public void selectMorePopupEntry(int index) {
            }
        });
        assertFalse(registry.isTestsSelected());

        registry.selectTests();
        assertTrue(registry.isTestsSelected());
        assertEquals(TabRegistry.TAB_MORE, registry.selectedTabIndex());
        assertEquals(registry.moreTabs().get(registry.moreTabIndex("Tests")).tab(), registry.getActiveMoreTab());

        registry.handleTabKey(TabRegistry.TAB_SOURCE);
        assertFalse(registry.isTestsSelected());

        // an opened project: Overview, Source and Upgrade, and Tests once a test ran; a click on its label shows it
        assertEquals(3, TabRegistry.openedProjectTabLabels(false).length);
        assertTrue(TabRegistry.openedProjectTabLabels(false)[2].toString().contains("Upgrade"));
        assertTrue(TabRegistry.openedProjectTabLabels(true)[3].toString().contains("Tests"));
        registry.selectOpenedProjectTab(3);
        assertTrue(registry.isTestsSelected());
        assertTrue(registry.isOpenedProjectMoreTab());
        assertEquals(3, registry.openedProjectTabIndex());
        registry.selectOpenedProjectTab(2);
        assertTrue(registry.isUpgradeSelected());
        assertTrue(registry.isOpenedProjectMoreTab());
        assertEquals(2, registry.openedProjectTabIndex());
        registry.selectOpenedProjectTab(1);
        assertEquals(TabRegistry.TAB_SOURCE, registry.selectedTabIndex());
        assertFalse(registry.isOpenedProjectMoreTab());
        assertEquals(1, registry.openedProjectTabIndex());
    }

    @Test
    void ollamaTabIsListedOnlyWhileTheMonitorSeesAServer() {
        TabRegistry.MoreTab ollama = registry.moreTabs().stream()
                .filter(mt -> "Ollama".equals(mt.name())).findFirst().orElseThrow();
        // the registry in this test has no monitor at all: never listed
        assertFalse(TabRegistry.isMoreTabActive(ollama, null));
        assertEquals("AI", ollama.group());
    }

    @Test
    void semanticTabFollowsTheRuntimeConsoleAndBelongsToAi() {
        TabRegistry.MoreTab semantic = moreTabNamed("Semantic");
        assertEquals("AI", semantic.group());
        IntegrationInfo info = new IntegrationInfo();
        info.devConsoles = Set.of("context");
        assertFalse(TabRegistry.isMoreTabActive(semantic, info));
        info.devConsoles = Set.of("context", "semantic-metadata");
        assertTrue(TabRegistry.isMoreTabActive(semantic, info));
    }

    @Test
    void everyMoreTabLabelHasMnemonicMarker() {
        for (TabRegistry.MoreTab mt : registry.moreTabs()) {
            assertTrue(mt.mnemonicIndex() >= 0,
                    "More tab '" + mt.name() + "' label must carry a '" + TuiIcons.MNEMONIC_MARKER + "' marker: "
                                                + mt.label());
        }
    }

    /**
     * Text fields, and the components and popups of the tabs that hold one. A tab holding one of these must tell the
     * monitor when it has the keyboard. Add the type of a new kind of text field here.
     */
    private static final Set<Class<?>> TEXT_FIELDS = Set.of(
            TextInputState.class, TextAreaState.class, FilterField.class, SearchHighlighter.class, SourceViewer.class,
            HttpProbe.class, GotoNodePopup.class, GotoRoutePopup.class, GotoSourceNodePopup.class);

    // CamelMonitor asks the active tab whether a text field has the keyboard (MonitorTab.isTextInputActive) before it
    // takes q, the digits and ? as global keys. A tab that does not answer has them act while the user types: q asked to
    // quit in the Type Converters filter, and in the search of the source shown in the Diagram and Routes tabs.
    @Test
    void everyTabWithATextFieldTellsTheMonitorWhenItHasTheKeyboard() {
        List<MonitorTab> tabs = new ArrayList<>();
        registry.allTabEntries().stream()
                .filter(entry -> entry.tabIndex() != TabRegistry.TAB_MORE)
                .forEach(entry -> tabs.add(entry.tab()));
        registry.moreTabs().forEach(mt -> tabs.add(mt.tab()));
        assertEquals(TabRegistry.NUM_TABS - 1 + registry.moreTabs().size(), tabs.size());

        for (MonitorTab tab : tabs) {
            Class<?> type = tab.getClass();
            if (holdsTextField(type)) {
                assertTrue(declares(type, "isTextInputActive"),
                        type.getSimpleName() + " holds a text field but does not override isTextInputActive()");
            }
        }
    }

    private static boolean holdsTextField(Class<?> type) {
        for (Class<?> c = type; c != AbstractTab.class && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                Class<?> fieldType = field.getType().isArray() ? field.getType().getComponentType() : field.getType();
                if (TEXT_FIELDS.contains(fieldType)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean declares(Class<?> type, String method) {
        for (Class<?> c = type; c != AbstractTab.class && c != Object.class; c = c.getSuperclass()) {
            try {
                c.getDeclaredMethod(method);
                return true;
            } catch (NoSuchMethodException e) {
                // look in the superclass
            }
        }
        return false;
    }

    @Test
    void moreTabIconsAreTwoColumnsWide() {
        for (TabRegistry.MoreTab mt : registry.moreTabs()) {
            assertEquals(2, CharWidth.of(mt.icon()), "Icon should be 2 terminal columns wide: " + mt.icon());
        }
    }

    @Test
    void moreTabRejectsLabelWithoutUsableMnemonicMarker() {
        // The record's compact constructor enforces the '&'-before-a-letter invariant that shortcut() relies on,
        // so a mistyped literal fails loudly at construction instead of throwing StringIndexOutOfBounds later.
        assertThrows(IllegalArgumentException.class,
                () -> new TabRegistry.MoreTab(TuiIcons.TAB_BEANS, "Beans", "Beans", null));
        assertThrows(IllegalArgumentException.class,
                () -> new TabRegistry.MoreTab(TuiIcons.TAB_BEANS, "Beans", "Beans&", null));
    }

    @Test
    void moreTabIndexResolvesSqlQueryByNameForEditSqlJump() {
        // Guards the selectMoreTab(moreTabIndex("SQL Query")) wiring that replaced a hardcoded index.
        int idx = registry.moreTabIndex("SQL Query");
        assertEquals("SQL Query", registry.moreTabs().get(idx).name());
        assertEquals(-1, registry.moreTabIndex("Nonexistent"), "Unknown name resolves to -1");
    }

    @Test
    void allTabEntriesExposeDigitsIconsAndMoreShortcuts() {
        List<TabRegistry.TabEntry> entries = registry.allTabEntries();
        // the Ollama tab is listed only while a server answers, and this registry has no monitor; the Tests tab once a
        // Citrus test was run, and none was, as the Replay tab once messages were replayed
        assertEquals(registry.moreTabs().size() - 3, registry.activeMoreTabs(null).size());
        assertTrue(registry.activeMoreTabs(null).stream().noneMatch(t -> "Tests".equals(t.name())));
        assertTrue(registry.activeMoreTabs(null).stream().noneMatch(t -> "Replay".equals(t.name())));
        assertEquals(9 + registry.activeMoreTabs(null).size(), entries.size());

        // Primary tabs: digit shortcuts 1-9, moreIndex -1, icon indexed by tabIndex.
        for (int i = 0; i < 9; i++) {
            TabRegistry.TabEntry e = entries.get(i);
            assertEquals(String.valueOf(i + 1), e.shortcut(), "Primary tab " + e.name() + " digit shortcut");
            assertEquals(-1, e.moreIndex(), "Primary tab " + e.name() + " has no More index");
            assertEquals(TuiIcons.PRIMARY_TAB_ICONS.get(e.tabIndex()), e.icon());
        }

        // More tabs: tabIndex TAB_MORE, ascending moreIndex into the full list, shortcut/name/icon carried from
        // the owning MoreTab; a tab that is not listed leaves a gap in the indexes.
        int previousIndex = -1;
        for (int i = 9; i < entries.size(); i++) {
            TabRegistry.TabEntry e = entries.get(i);
            TabRegistry.MoreTab mt = registry.moreTabs().get(e.moreIndex());
            assertEquals(TabRegistry.TAB_MORE, e.tabIndex());
            assertTrue(e.moreIndex() > previousIndex, "More indexes ascend");
            previousIndex = e.moreIndex();
            assertEquals(String.valueOf(mt.shortcut()), e.shortcut());
            assertEquals(mt.name(), e.name());
            assertEquals(mt.icon(), e.icon());
        }
    }

    @Test
    void browseAndConfigurationHighlightTheirShortcutLetter() {
        // Regression guard: these two historically underlined the wrong letter when a hand-maintained index array
        // drifted. The '&' marker now pins the highlight to the actual shortcut.
        TabRegistry.MoreTab browse = moreTabNamed("Browse Endpoints");
        assertEquals(0, browse.mnemonicIndex(), "Should underline the 'B' in [B]rowse Endpoints");
        assertEquals('B', browse.shortcut());

        TabRegistry.MoreTab configuration = moreTabNamed("Configuration");
        assertEquals(0, configuration.mnemonicIndex(), "Should underline the 'C' in [C]onfiguration");
        assertEquals('C', configuration.shortcut());
    }

    @Test
    void spansTabKeepsProgrammaticNameButOTelPopupLabel() {
        TabRegistry.MoreTab spans = moreTabNamed("Spans");
        assertEquals("Spans", spans.name(), "MCP/Go-to lookup name must stay 'Spans'");
        assertEquals("OTel Spans", spans.displayName(), "Popup shows the OTel-qualified label");
        assertEquals('O', spans.shortcut());
    }

    private TabRegistry.MoreTab moreTabNamed(String name) {
        return registry.moreTabs().stream()
                .filter(mt -> mt.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No More tab named " + name));
    }

    @Test
    void tabConstantsAreSequential() {
        assertEquals(0, TabRegistry.TAB_OVERVIEW, "TAB_OVERVIEW should be 0");
        assertEquals(1, TabRegistry.TAB_SOURCE, "TAB_SOURCE should be 1");
        assertEquals(2, TabRegistry.TAB_LOG, "TAB_LOG should be 2");
        assertEquals(3, TabRegistry.TAB_TIMELINE, "TAB_TIMELINE should be 3");
        assertEquals(4, TabRegistry.TAB_DIAGRAM, "TAB_DIAGRAM should be 4");
        assertEquals(5, TabRegistry.TAB_ROUTES, "TAB_ROUTES should be 5");
        assertEquals(6, TabRegistry.TAB_ENDPOINTS, "TAB_ENDPOINTS should be 6");
        assertEquals(7, TabRegistry.TAB_HISTORY, "TAB_HISTORY should be 7");
        assertEquals(8, TabRegistry.TAB_ERRORS, "TAB_ERRORS should be 8");
        assertEquals(9, TabRegistry.TAB_MORE, "TAB_MORE should be 9");
    }

    @Test
    void numTabsMatchesLastTabPlusOne() {
        assertEquals(TabRegistry.TAB_MORE + 1, TabRegistry.NUM_TABS,
                "NUM_TABS should be one more than the last tab index");
    }

    @Test
    void numTabsIsTen() {
        assertEquals(10, TabRegistry.NUM_TABS, "NUM_TABS should be 10");
    }

    @Test
    void tabConstantsAreUnique() {
        int[] tabs = {
                TabRegistry.TAB_OVERVIEW, TabRegistry.TAB_LOG, TabRegistry.TAB_TIMELINE,
                TabRegistry.TAB_DIAGRAM, TabRegistry.TAB_ROUTES, TabRegistry.TAB_ENDPOINTS,
                TabRegistry.TAB_SOURCE, TabRegistry.TAB_HISTORY, TabRegistry.TAB_ERRORS,
                TabRegistry.TAB_MORE
        };
        for (int i = 0; i < tabs.length; i++) {
            for (int j = i + 1; j < tabs.length; j++) {
                assertTrue(tabs[i] != tabs[j],
                        "Tab constants should be unique, but index " + i + " and " + j + " are both " + tabs[i]);
            }
        }
    }

    @Test
    void allTabIndicesAreNonNegative() {
        assertTrue(TabRegistry.TAB_OVERVIEW >= 0, "TAB_OVERVIEW should be non-negative");
        assertTrue(TabRegistry.TAB_LOG >= 0, "TAB_LOG should be non-negative");
        assertTrue(TabRegistry.TAB_TIMELINE >= 0, "TAB_TIMELINE should be non-negative");
        assertTrue(TabRegistry.TAB_DIAGRAM >= 0, "TAB_DIAGRAM should be non-negative");
        assertTrue(TabRegistry.TAB_ROUTES >= 0, "TAB_ROUTES should be non-negative");
        assertTrue(TabRegistry.TAB_ENDPOINTS >= 0, "TAB_ENDPOINTS should be non-negative");
        assertTrue(TabRegistry.TAB_SOURCE >= 0, "TAB_SOURCE should be non-negative");
        assertTrue(TabRegistry.TAB_HISTORY >= 0, "TAB_HISTORY should be non-negative");
        assertTrue(TabRegistry.TAB_ERRORS >= 0, "TAB_ERRORS should be non-negative");
        assertTrue(TabRegistry.TAB_MORE >= 0, "TAB_MORE should be non-negative");
    }

    @Test
    void allTabIndicesAreLessThanNumTabs() {
        assertTrue(TabRegistry.TAB_OVERVIEW < TabRegistry.NUM_TABS);
        assertTrue(TabRegistry.TAB_LOG < TabRegistry.NUM_TABS);
        assertTrue(TabRegistry.TAB_TIMELINE < TabRegistry.NUM_TABS);
        assertTrue(TabRegistry.TAB_DIAGRAM < TabRegistry.NUM_TABS);
        assertTrue(TabRegistry.TAB_ROUTES < TabRegistry.NUM_TABS);
        assertTrue(TabRegistry.TAB_ENDPOINTS < TabRegistry.NUM_TABS);
        assertTrue(TabRegistry.TAB_SOURCE < TabRegistry.NUM_TABS);
        assertTrue(TabRegistry.TAB_HISTORY < TabRegistry.NUM_TABS);
        assertTrue(TabRegistry.TAB_ERRORS < TabRegistry.NUM_TABS);
        assertTrue(TabRegistry.TAB_MORE < TabRegistry.NUM_TABS);
    }
}
