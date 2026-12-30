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
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import dev.tamboui.text.Line;
import dev.tamboui.widgets.tabs.TabsState;

/**
 * Owns all tab instances, tab index constants, and tab navigation logic. Extracted from {@link CamelMonitor} to reduce
 * class size.
 */
class TabRegistry {

    // Tab indices
    static final int TAB_OVERVIEW = 0;
    static final int TAB_SOURCE = 1;
    static final int TAB_LOG = 2;
    static final int TAB_TIMELINE = 3;
    static final int TAB_DIAGRAM = 4;
    static final int TAB_ROUTES = 5;
    static final int TAB_ENDPOINTS = 6;
    static final int TAB_HISTORY = 7;
    static final int TAB_ERRORS = 8;
    static final int TAB_MORE = 9;

    static final int NUM_TABS = 10;

    /**
     * The More popup, which {@link PopupManager} draws: the registry opens it for the More tab and keeps its selection
     * in step.
     */
    interface TabCallbacks {
        void openMorePopup();

        void closeMorePopup();

        void selectMorePopupEntry(int index);
    }

    private final TabsState tabsState;
    private TabCallbacks callbacks;

    // Tab instances
    private LogTab logTab;
    private DiagramTab diagramTab;
    private RoutesTab routesTab;
    private ConsumersTab consumersTab;
    private ProducersTab producersTab;
    private EventTab eventTab;
    private RouteControllerTab routeControllerTab;
    private EndpointsTab endpointsTab;
    private NetworkTab networkTab;
    private HttpTab httpTab;
    private SourceTab sourceTab;
    private HealthTab healthTab;
    private HistoryTab historyTab;
    private CircuitBreakerTab circuitBreakerTab;
    private ChaosTab chaosTab;
    private TestsTab testsTab;
    private ReplayTab replayTab;
    private TimelineTab timelineTab;
    private ErrorsTab errorsTab;
    private MetricsTab metricsTab;
    private StartupTab startupTab;
    private ConfigurationTab configurationTab;
    private BeansTab beansTab;
    private SemanticTab semanticTab;
    private BrowseTab browseTab;
    private CatalogTab catalogTab;
    private ClasspathTab classpathTab;
    private MavenDependenciesTab mavenDependenciesTab;
    private CveAuditTab cveAuditTab;
    private UpgradeTab upgradeTab;
    private InflightTab inflightTab;
    private MemoryTab memoryTab;
    private HeapHistogramTab heapHistogramTab;
    private MemoryLeakTab memoryLeakTab;
    private JfrTab jfrTab;
    private ThreadsTab threadsTab;
    private SpansTab spansTab;
    private ProcessTab processTab;
    private OverviewTab overviewTab;
    private KafkaTab kafkaTab;
    private DataSourceTab dataSourceTab;
    private SqlQueryTab sqlQueryTab;
    private InternalTasksTab internalTasksTab;
    private SqlTraceTab sqlTraceTab;
    private TypeConvertersTab typeConvertersTab;
    private TransformersTab transformersTab;
    private TransformTab transformTab;
    private SecretsTab secretsTab;
    private OllamaTab ollamaTab;

    private MonitorTab activeMoreTab;
    private List<MoreTab> moreTabs;

    TabRegistry(TabsState tabsState) {
        this.tabsState = tabsState;
    }

    void setCallbacks(TabCallbacks callbacks) {
        this.callbacks = callbacks;
    }

    void initTabs(MonitorContext ctx, DataRefreshService dataService, Runnable resetIntegrationTabState) {
        logTab = new LogTab(ctx);
        diagramTab = new DiagramTab(ctx);
        routesTab = new RoutesTab(ctx);
        consumersTab = new ConsumersTab(ctx);
        producersTab = new ProducersTab(ctx);
        eventTab = new EventTab(ctx);
        routeControllerTab = new RouteControllerTab(ctx);
        kafkaTab = new KafkaTab(ctx);
        dataSourceTab = new DataSourceTab(ctx);
        heapHistogramTab = new HeapHistogramTab(ctx);
        memoryLeakTab = new MemoryLeakTab(ctx);
        jfrTab = new JfrTab(ctx);
        sqlQueryTab = new SqlQueryTab(ctx);
        internalTasksTab = new InternalTasksTab(ctx);
        sqlTraceTab = new SqlTraceTab(ctx);
        typeConvertersTab = new TypeConvertersTab(ctx);
        transformersTab = new TransformersTab(ctx);
        transformTab = new TransformTab(ctx);
        secretsTab = new SecretsTab(ctx);
        endpointsTab = new EndpointsTab(ctx, dataService.metrics());
        networkTab = new NetworkTab(ctx, dataService.metrics());
        httpTab = new HttpTab(ctx);
        sourceTab = new SourceTab(ctx);
        healthTab = new HealthTab(ctx);
        historyTab = new HistoryTab(ctx, dataService.traces(), dataService.traceFilePositions());
        circuitBreakerTab = new CircuitBreakerTab(ctx, dataService.metrics());
        chaosTab = new ChaosTab(ctx);
        testsTab = new TestsTab(ctx);
        replayTab = new ReplayTab(ctx);
        timelineTab = new TimelineTab(ctx);
        errorsTab = new ErrorsTab(ctx);
        metricsTab = new MetricsTab(ctx);
        startupTab = new StartupTab(ctx);
        configurationTab = new ConfigurationTab(ctx);
        beansTab = new BeansTab(ctx);
        semanticTab = new SemanticTab(ctx);
        browseTab = new BrowseTab(ctx);
        catalogTab = new CatalogTab(ctx);
        classpathTab = new ClasspathTab(ctx);
        mavenDependenciesTab = new MavenDependenciesTab(ctx);
        cveAuditTab = new CveAuditTab(ctx);
        upgradeTab = new UpgradeTab(ctx);
        inflightTab = new InflightTab(ctx);
        memoryTab = new MemoryTab(ctx, dataService.metrics());
        threadsTab = new ThreadsTab(ctx);
        spansTab = new SpansTab(ctx, dataService.otelSpans());
        processTab = new ProcessTab(ctx);
        OllamaMonitor ollamaMonitor = ctx.ollamaMonitor;
        ollamaTab = new OllamaTab(ctx, ollamaMonitor);
        overviewTab = new OverviewTab(
                ctx, dataService.metrics(), dataService.stoppingPids(),
                resetIntegrationTabState);

        wireCrossTabActions(ctx);
        moreTabs = buildMoreTabs(ctx, ollamaMonitor);
    }

    /**
     * Single source of truth for the More submenu: icon, programmatic name, mnemonic label, tab instance, and group.
     * Tabs are ordered by group (Routing, Observability, AI, Data, JVM, Project), alphabetically within each group. The
     * group field drives divider rendering in the More popup.
     */
    private List<MoreTab> buildMoreTabs(MonitorContext ctx, OllamaMonitor ollamaMonitor) {
        return List.of(
                // Routing
                new MoreTab(
                        TuiIcons.TAB_BROWSE, "Browse Endpoints", "&Browse Endpoints", browseTab, "Routing",
                        List.of(), info -> info.hasBrowseableEndpoints),
                new MoreTab(TuiIcons.TAB_CONSUMERS, "Consumers", "&Consumers", consumersTab, "Routing"),
                new MoreTab(
                        TuiIcons.TAB_HTTP, "HTTP", "&HTTP", httpTab, "Routing",
                        List.of("platform-http"), info -> !info.httpEndpoints.isEmpty()),
                new MoreTab(TuiIcons.TAB_INFLIGHT, "Inflight", "&Inflight", inflightTab, "Routing"),
                new MoreTab(
                        TuiIcons.TAB_PRODUCERS, "Producers", "&Producers", producersTab, "Routing",
                        List.of(), info -> !info.producers.isEmpty()),
                new MoreTab(
                        TuiIcons.TAB_ROUTE_CONTROLLER, "Route Controller", "&Route Controller", routeControllerTab,
                        "Routing",
                        List.of(), info -> "SupervisingRouteController".equals(info.routeControllerType)),
                // Observability
                new MoreTab(
                        TuiIcons.TAB_CHAOS, "Chaos", "C&haos", chaosTab, "Observability",
                        List.of("chaos")),
                new MoreTab(
                        TuiIcons.TAB_CIRCUIT_BREAKER, "Circuit Breaker", "&Circuit Breaker", circuitBreakerTab,
                        "Observability",
                        List.of("resilience4j", "fault-tolerance")),
                new MoreTab(TuiIcons.TAB_HEALTH, "Health", "&Health", healthTab, "Observability"),
                new MoreTab(
                        TuiIcons.TAB_METRICS, "Metrics", "&Metrics", metricsTab, "Observability",
                        List.of("micrometer")),
                new MoreTab(
                        TuiIcons.TAB_NETWORK, "Network Services", "&Network Services", networkTab, "Observability",
                        List.of(), info -> !info.services.isEmpty()),
                new MoreTab(TuiIcons.TAB_EVENTS, "Events", "&Exchange Events", eventTab, "Observability"),
                new MoreTab(
                        TuiIcons.TAB_RECOVERY_TASKS, "Recovery Tasks", "&Recovery Tasks", internalTasksTab,
                        "Observability",
                        List.of(), info -> !info.internalTasks.isEmpty()),
                new MoreTab(
                        TuiIcons.TAB_SPANS, "Spans", "&OTel Spans", spansTab, "Observability",
                        List.of("opentelemetry")),
                new MoreTab(
                        TuiIcons.TAB_JFR, "JFR", "J&FR", jfrTab, "Observability",
                        List.of("jfr")),
                // AI
                new MoreTab(TuiIcons.MCP_BRAIN, "Semantic", "&Semantic", semanticTab, "AI", List.of("semantic-metadata")),
                new MoreTab(
                        TuiIcons.TAB_OLLAMA, "Ollama", "&Ollama", ollamaTab, "AI", List.of(), null,
                        // listed only while an Ollama server answers; the monitor probes in the background
                        () -> ollamaMonitor != null && ollamaMonitor.isAvailable()),
                new MoreTab(
                        TuiIcons.TAB_DATASOURCE, "JDBC DataSource", "&JDBC DataSource", dataSourceTab, "Data",
                        List.of(), info -> !info.dataSources.isEmpty()),
                new MoreTab(
                        TuiIcons.TAB_KAFKA, "Kafka", "&Kafka", kafkaTab, "Data",
                        List.of("kafka")),
                new MoreTab(
                        TuiIcons.TAB_SECRETS, "Secrets", "&Secrets", secretsTab, "Data",
                        List.of("aws-secrets", "azure-secrets", "gcp-secrets", "hashicorp-secrets",
                                "ibm-secrets", "kubernetes-secrets", "kubernetes-configmaps"),
                        info -> !info.vaultSecrets.isEmpty()),
                new MoreTab(
                        TuiIcons.TAB_SQL_QUERY, "SQL Query", "S&QL Query", sqlQueryTab, "Data",
                        List.of(), info -> !info.dataSources.isEmpty()),
                new MoreTab(
                        TuiIcons.TAB_SQL_TRACE, "SQL Trace", "S&QL Trace", sqlTraceTab, "Data",
                        List.of(), info -> !info.dataSources.isEmpty()),
                // no integration is needed: without one the script runs in a local scratch context
                new MoreTab(TuiIcons.TAB_TRANSFORM, "Transform", "T&ransform", transformTab, "Data"),
                // JVM
                new MoreTab(TuiIcons.TAB_CLASSPATH, "Classpath", "&Classpath", classpathTab, "JVM"),
                new MoreTab(TuiIcons.TAB_HEAP, "Heap Memory Histogram", "Heap &Memory Histogram", heapHistogramTab, "JVM"),
                new MoreTab(TuiIcons.TAB_MEMORY, "Memory Usage", "&Memory Usage", memoryTab, "JVM"),
                new MoreTab(TuiIcons.TAB_MEMORY_LEAK, "Memory Leak", "&Memory Leak", memoryLeakTab, "JVM"),
                new MoreTab(TuiIcons.TAB_PROCESS, "Process", "&Process", processTab, "JVM"),
                new MoreTab(TuiIcons.TAB_STARTUP, "Startup", "&Startup", startupTab, "JVM"),
                new MoreTab(TuiIcons.TAB_THREADS, "Threads", "&Threads", threadsTab, "JVM"),
                // Project
                new MoreTab(TuiIcons.TAB_BEANS, "Beans", "&Beans", beansTab, "Project"),
                new MoreTab(TuiIcons.TAB_CATALOG, "Catalog", "&Catalog", catalogTab, "Project"),
                new MoreTab(TuiIcons.TAB_CONFIGURATION, "Configuration", "&Configuration", configurationTab, "Project"),
                new MoreTab(TuiIcons.TAB_CVE_AUDIT, "CVE Audit", "C&VE Audit", cveAuditTab, "Project"),
                new MoreTab(
                        TuiIcons.TAB_MAVEN_DEPENDENCIES, "Maven Dependencies", "&Maven Dependencies",
                        mavenDependenciesTab,
                        "Project"),
                new MoreTab(
                        TuiIcons.TAB_REPLAY, "Replay", "&Replay", replayTab, "Project", List.of(), null,
                        // listed once recorded messages were replayed (F2, Replay Messages)
                        () -> !ctx.messageReplays.isEmpty()),
                new MoreTab(
                        TuiIcons.TAB_TESTS, "Tests", "&Tests", testsTab, "Project", List.of(), null,
                        // listed once a Citrus test was run from the run options form
                        () -> !ctx.citrusTestRuns.isEmpty()),
                new MoreTab(
                        TuiIcons.TAB_TYPE_CONVERTERS, "Type Converters", "T&ype Converters",
                        typeConvertersTab, "Project"),
                new MoreTab(
                        TuiIcons.TAB_TRANSFORMERS, "Transformers", "Trans&formers",
                        transformersTab, "Project",
                        List.of(), info -> info.transformerCount > 0),
                new MoreTab(TuiIcons.TAB_UPGRADE, "Upgrade", "&Upgrade", upgradeTab, "Project"));
    }

    // ---- Tab access ----

    /** The tab on screen is a route diagram with messages moving through it: it is time for its next frame. */
    boolean isFlowFrameDue() {
        return activeTab() instanceof AbstractDiagramTab tab && tab.isFlowFrameDue();
    }

    TransformTab transformTab() {
        return transformTab;
    }

    MonitorTab activeTab() {
        int selected = tabsState.selected();
        return selected == TAB_MORE ? activeMoreTab : primaryTab(selected);
    }

    /** The tab of a digit key (1-9); null for the More tab, whose tab is the one chosen in its popup. */
    private MonitorTab primaryTab(int index) {
        return switch (index) {
            case TAB_OVERVIEW -> overviewTab;
            case TAB_LOG -> logTab;
            case TAB_TIMELINE -> timelineTab;
            case TAB_DIAGRAM -> diagramTab;
            case TAB_ROUTES -> routesTab;
            case TAB_ENDPOINTS -> endpointsTab;
            case TAB_SOURCE -> sourceTab;
            case TAB_HISTORY -> historyTab;
            case TAB_ERRORS -> errorsTab;
            default -> null;
        };
    }

    MonitorTab findTabByName(String name) {
        for (TabEntry entry : allTabEntries()) {
            if (entry.name().equalsIgnoreCase(name)) {
                return entry.tab();
            }
        }
        return null;
    }

    MonitorTab getActiveMoreTab() {
        return activeMoreTab;
    }

    int selectedTabIndex() {
        return tabsState.selected();
    }

    // ---- Navigation ----

    /**
     * Selects a tab by its digit key: the tab is told ({@link MonitorTab#onTabSelected()}) and fetches what it shows;
     * the More tab opens its popup instead.
     */
    boolean handleTabKey(int tab) {
        if (tab != TAB_OVERVIEW) {
            // leaving the Overview tab: what it has selected is the integration the other tabs show
            overviewTab.selectCurrentIntegration();
            routesTab.preloadDiagram();
            diagramTab.preloadDiagram();
        }
        if (tab == TAB_MORE) {
            callbacks.openMorePopup();
            return true;
        }
        callbacks.closeMorePopup();
        MonitorTab selected = primaryTab(tab);
        if (selected != null) {
            selected.onTabSelected();
        }
        tabsState.select(tab);
        return true;
    }

    /**
     * The actions of a tab that open another tab: SQL Trace edits its query in SQL Query, ! opens Chaos, t tries a
     * message in Transform.
     */
    private void wireCrossTabActions(MonitorContext ctx) {
        ctx.chaosHere = target -> {
            selectMoreTab(moreTabIndex("Chaos"));
            chaosTab.openAt(target);
        };
        ctx.chaosRule = rule -> {
            selectMoreTab(moreTabIndex("Chaos"));
            chaosTab.openRule(rule);
        };
        ctx.tryInTransform = sample -> {
            selectMoreTab(moreTabIndex("Transform"));
            transformTab.trySample(sample);
        };
        ctx.showReplay = () -> selectMoreTab(moreTabIndex("Replay"));
        ctx.openFromAbout = target -> {
            if (target.endpoint() != null) {
                handleTabKey(TAB_ENDPOINTS);
                endpointsTab.selectEndpoint(target.endpoint(), target.routeId());
            } else {
                handleTabKey(TAB_DIAGRAM);
                diagramTab.openRoute(target.routeId());
            }
        };
        mavenDependenciesTab.setCveAudit(cveAuditTab, term -> {
            selectMoreTab(moreTabIndex("CVE Audit"));
            cveAuditTab.setFilter(term);
        });
        sqlTraceTab.setEditSqlAction(sql -> {
            selectMoreTab(moreTabIndex("SQL Query"));
            sqlQueryTab.setInputValue("sql", sql);
        });
    }

    void selectMoreTab(int index) {
        callbacks.selectMorePopupEntry(index);
        activeMoreTab = index >= 0 && index < moreTabs.size() ? moreTabs.get(index).tab() : null;
        if (activeMoreTab != null) {
            overviewTab.selectCurrentIntegration();
            tabsState.select(TAB_MORE);
            activeMoreTab.onTabSelected();
        }
    }

    /** Whether the Tests tab is shown: the tests are of no integration, so an opened project shows it as well. */
    boolean isTestsSelected() {
        return tabsState.selected() == TAB_MORE && activeMoreTab == testsTab;
    }

    /** Whether a tab under More is shown that an opened project has too: Upgrade and Tests. */
    boolean isOpenedProjectMoreTab() {
        return isTestsSelected() || isUpgradeSelected();
    }

    /** Whether the Upgrade tab is shown. */
    boolean isUpgradeSelected() {
        return tabsState.selected() == TAB_MORE && activeMoreTab == upgradeTab;
    }

    /** Shows the Upgrade tab. */
    boolean selectUpgrade() {
        selectMoreTab(moreTabIndex("Upgrade"));
        return true;
    }

    /** Shows the Tests tab. */
    boolean selectTests() {
        selectMoreTab(moreTabIndex("Tests"));
        return true;
    }

    /**
     * The tabs of an opened project: Overview, Source and Upgrade, which need no running integration, and Tests (key 0)
     * once a test ran, as the tests of a project are run from its run options.
     */
    static Line[] openedProjectTabLabels(boolean withTests) {
        Line overview = Line.from(TuiIcons.primaryTabHeader(TuiIcons.TAB_OVERVIEW, "1", "Overview"));
        Line source = Line.from(TuiIcons.primaryTabHeader(TuiIcons.TAB_SOURCE, "2", "Source"));
        Line upgrade = Line.from(TuiIcons.primaryTabHeader(TuiIcons.TAB_UPGRADE, "3", "Upgrade"));
        return withTests
                ? new Line[] {
                        overview, source, upgrade,
                        Line.from(TuiIcons.primaryTabHeader(TuiIcons.TAB_TESTS, "0", "Tests")) }
                : new Line[] { overview, source, upgrade };
    }

    /** The index of the label of the tab an opened project shows, see {@link #openedProjectTabLabels(boolean)}. */
    int openedProjectTabIndex() {
        if (isTestsSelected()) {
            return 3;
        }
        if (isUpgradeSelected()) {
            return 2;
        }
        return tabsState.selected() == TAB_SOURCE ? 1 : 0;
    }

    /** Shows the tab of an opened project at the index of its label: Overview, Source, Upgrade or Tests. */
    void selectOpenedProjectTab(int index) {
        if (index == 3) {
            selectTests();
        } else if (index == 2) {
            selectUpgrade();
        } else {
            handleTabKey(index == 1 ? TAB_SOURCE : TAB_OVERVIEW);
        }
    }

    void resetIntegrationTabState(DataRefreshService dataService, FilesBrowser filesBrowser) {
        diagramTab.onIntegrationChanged();
        routesTab.onIntegrationChanged();
        sourceTab.onIntegrationChanged();
        logTab.onIntegrationChanged();
        historyTab.onIntegrationChanged();
        for (MoreTab mt : moreTabs) {
            mt.tab().onIntegrationChanged();
        }
        // the tabs load their data when shown: the one on screen loads now, for the new integration
        int selected = tabsState.selected();
        MonitorTab shown = selected == TAB_MORE ? activeMoreTab : primaryTab(selected);
        if (shown != null) {
            shown.onTabSelected();
        }
        dataService.otelSpans().set(List.of());
        dataService.genAiUsage().set(GenAiConsoleUsage.NONE);

        filesBrowser.reset();
    }

    void navigateUp() {
        activeTab().navigateUp();
    }

    void navigateDown() {
        activeTab().navigateDown();
    }

    // ---- Typed tab accessors ----

    LogTab logTab() {
        return logTab;
    }

    DiagramTab diagramTab() {
        return diagramTab;
    }

    RoutesTab routesTab() {
        return routesTab;
    }

    HttpTab httpTab() {
        return httpTab;
    }

    SourceTab sourceTab() {
        return sourceTab;
    }

    HealthTab healthTab() {
        return healthTab;
    }

    HistoryTab historyTab() {
        return historyTab;
    }

    ErrorsTab errorsTab() {
        return errorsTab;
    }

    TimelineTab timelineTab() {
        return timelineTab;
    }

    BeansTab beansTab() {
        return beansTab;
    }

    SpansTab spansTab() {
        return spansTab;
    }

    SemanticTab semanticTab() {
        return semanticTab;
    }

    OllamaTab ollamaTab() {
        return ollamaTab;
    }

    OverviewTab overviewTab() {
        return overviewTab;
    }

    SqlQueryTab sqlQueryTab() {
        return sqlQueryTab;
    }

    ClasspathTab classpathTab() {
        return classpathTab;
    }

    MavenDependenciesTab mavenDependenciesTab() {
        return mavenDependenciesTab;
    }

    CatalogTab catalogTab() {
        return catalogTab;
    }

    CveAuditTab cveAuditTab() {
        return cveAuditTab;
    }

    // ---- Tab entries for Go-to and MCP ----

    record TabEntry(String icon, String name, String description, String shortcut, int tabIndex, int moreIndex,
            MonitorTab tab) {

        TabEntry(String icon, String name, String description, String shortcut, int tabIndex, int moreIndex) {
            this(icon, name, description, shortcut, tabIndex, moreIndex, null);
        }
    }

    /**
     * A "More" submenu tab. Bundles its icon, programmatic {@code name} (used for tab lookup and the Go to… popup),
     * popup {@code label} carrying a {@value TuiIcons#MNEMONIC_MARKER} shortcut marker, and the tab instance. The
     * shortcut letter and its highlight offset are derived from {@code label} via
     * {@link TuiIcons#mnemonicIndex(String)}, so there is no separate index or shortcut list to keep aligned.
     *
     * @param requiredConsoles dev console IDs that must be present (any-of) for this tab to be active; empty = always
     *                         active
     * @param activeWhen       runtime predicate on IntegrationInfo; null = always active (after console check)
     * @param availableWhen    runtime check independent of any integration (e.g. a local service answers); null =
     *                         always available. Unlike {@code activeWhen} it also applies when nothing is selected.
     */
    record MoreTab(String icon, String name, String label, MonitorTab tab, String group,
            List<String> requiredConsoles, Predicate<IntegrationInfo> activeWhen, BooleanSupplier availableWhen) {

        MoreTab(String icon, String name, String label, MonitorTab tab, String group,
                List<String> requiredConsoles, Predicate<IntegrationInfo> activeWhen) {
            this(icon, name, label, tab, group, requiredConsoles, activeWhen, null);
        }

        MoreTab(String icon, String name, String label, MonitorTab tab, String group,
                List<String> requiredConsoles) {
            this(icon, name, label, tab, group, requiredConsoles, null, null);
        }

        MoreTab(String icon, String name, String label, MonitorTab tab, String group) {
            this(icon, name, label, tab, group, List.of(), null, null);
        }

        MoreTab(String icon, String name, String label, MonitorTab tab) {
            this(icon, name, label, tab, null, List.of(), null, null);
        }

        MoreTab {
            int i = TuiIcons.mnemonicIndex(label);
            if (i < 0 || i >= TuiIcons.stripMnemonic(label).length()) {
                throw new IllegalArgumentException(
                        "label must contain a '" + TuiIcons.MNEMONIC_MARKER + "' marker before a letter: " + label);
            }
        }

        String displayName() {
            return TuiIcons.stripMnemonic(label);
        }

        int mnemonicIndex() {
            return TuiIcons.mnemonicIndex(label);
        }

        char shortcut() {
            return Character.toUpperCase(displayName().charAt(mnemonicIndex()));
        }
    }

    List<MoreTab> moreTabs() {
        return moreTabs;
    }

    static boolean isMoreTabActive(MoreTab mt, IntegrationInfo info) {
        if (mt.availableWhen() != null && !mt.availableWhen().getAsBoolean()) {
            return false;
        }
        if (mt.requiredConsoles().isEmpty() && mt.activeWhen() == null) {
            return true;
        }
        if (info == null) {
            return true;
        }
        if (!mt.requiredConsoles().isEmpty()) {
            if (info.devConsoles.isEmpty()) {
                // old Camel without devConsoles reporting — show all
            } else if (mt.requiredConsoles().stream().noneMatch(info.devConsoles::contains)) {
                return false;
            }
        }
        if (mt.activeWhen() != null && !mt.activeWhen().test(info)) {
            return false;
        }
        return true;
    }

    List<MoreTab> activeMoreTabs(IntegrationInfo info) {
        return moreTabs.stream().filter(mt -> isMoreTabActive(mt, info)).toList();
    }

    /** Position of the More tab with the given programmatic {@link MoreTab#name() name}, or -1 when absent. */
    int moreTabIndex(String name) {
        for (int i = 0; i < moreTabs.size(); i++) {
            if (moreTabs.get(i).name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    List<TabEntry> allTabEntries() {
        return allTabEntries(null);
    }

    List<TabEntry> allTabEntries(IntegrationInfo info) {
        List<TabEntry> entries = new ArrayList<>();
        entries.add(
                new TabEntry(icon(TAB_OVERVIEW), "Overview", overviewTab.description(), "1", TAB_OVERVIEW, -1, overviewTab));
        entries.add(new TabEntry(icon(TAB_SOURCE), "Source", sourceTab.description(), "2", TAB_SOURCE, -1, sourceTab));
        entries.add(new TabEntry(icon(TAB_LOG), "Log", logTab.description(), "3", TAB_LOG, -1, logTab));
        entries.add(
                new TabEntry(icon(TAB_TIMELINE), "Timeline", timelineTab.description(), "4", TAB_TIMELINE, -1, timelineTab));
        entries.add(new TabEntry(icon(TAB_DIAGRAM), "Diagram", diagramTab.description(), "5", TAB_DIAGRAM, -1, diagramTab));
        entries.add(new TabEntry(icon(TAB_ROUTES), "Routes", routesTab.description(), "6", TAB_ROUTES, -1, routesTab));
        entries.add(new TabEntry(
                icon(TAB_ENDPOINTS), "Endpoints", endpointsTab.description(), "7", TAB_ENDPOINTS, -1, endpointsTab));
        entries.add(new TabEntry(icon(TAB_HISTORY), "Inspect", historyTab.description(), "8", TAB_HISTORY, -1, historyTab));
        entries.add(new TabEntry(icon(TAB_ERRORS), "Errors", errorsTab.description(), "9", TAB_ERRORS, -1, errorsTab));
        for (int i = 0; i < moreTabs.size(); i++) {
            MoreTab mt = moreTabs.get(i);
            if (!isMoreTabActive(mt, info)) {
                continue;
            }
            entries.add(new TabEntry(
                    mt.icon(), mt.name(), mt.tab().description(), String.valueOf(mt.shortcut()),
                    TAB_MORE, i, mt.tab()));
        }
        return entries;
    }

    private static String icon(int primaryTabIndex) {
        return TuiIcons.PRIMARY_TAB_ICONS.get(primaryTabIndex);
    }
}
