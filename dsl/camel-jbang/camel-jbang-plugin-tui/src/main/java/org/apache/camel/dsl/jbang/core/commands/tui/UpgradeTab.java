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

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import dev.tamboui.layout.Constraint;
import dev.tamboui.layout.Layout;
import dev.tamboui.layout.Rect;
import dev.tamboui.markdown.MarkdownView;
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
import dev.tamboui.widgets.paragraph.Paragraph;
import dev.tamboui.widgets.table.Cell;
import dev.tamboui.widgets.table.Row;
import dev.tamboui.widgets.table.Table;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.ai.ProjectArtifacts;
import org.apache.camel.dsl.jbang.core.commands.update.ProjectUpgradeCheck;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeData;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeTargets;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.tooling.maven.MavenDownloaderImpl;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.*;

/**
 * The Upgrade tab: what an upgrade of the integration to a newer Camel version brings, as {@code camel update check}
 * tells it for a project. The release in use, the security advisories the upgrade fixes, the components that are gone,
 * and the notes of the upgrade guides about what the integration uses (CAMEL-27352). An opened project that is not
 * running is checked from its files (CAMEL-29027). It only reads. With {@code c} it compares the CVEs of the releases
 * ({@link UpgradeCvesView}).
 */
class UpgradeTab extends AbstractTableTab {

    private static final int SUMMARY_HEIGHT = 6;

    private final FilterField filter = new FilterField(this::toFirstRow);

    // the releases, advisories and guides of the catalog, read once on the background thread
    private volatile UpgradeData data;

    // the rest is only used on the render thread
    private int detailScroll;
    private boolean all;
    private String lastPid;
    private boolean loading;
    private String errorMessage;
    private List<String> targets = List.of();
    private UpgradeReport report;
    private List<UpgradeItem> items = List.of();
    // counts the loads, so the result of an earlier one is dropped
    private int load;
    // the files the report of an opened project is from, to see that they changed
    private String projectFiles;
    // the CVEs view (c), whether it is on screen, and its data for the target of the report, null until it is loaded
    private boolean cvesView;
    private boolean cvesLoading;
    private UpgradeCvesView.Result cves;

    UpgradeTab(MonitorContext ctx) {
        super(ctx, "impact", "release", "about");
    }

    @Override
    protected int getRowCount() {
        return visibleItems().size();
    }

    @Override
    protected boolean selectsFirstRow() {
        return true;
    }

    @Override
    public void onTabSelected() {
        String pid = ctx.selectedPid;
        if (pid != null && !pid.equals(lastPid)) {
            clear();
            lastPid = pid;
            load(null);
        } else if (projectFiles != null && !loading && !projectFiles.equals(projectFiles(ctx.findSelectedIntegration()))) {
            // the project was changed, such as its Camel version
            load(report != null ? report.to() : null);
        }
    }

    @Override
    public boolean ensureDataLoaded() {
        onTabSelected();
        return true;
    }

    @Override
    public String dataLoadError() {
        if (errorMessage != null) {
            return errorMessage;
        }
        if (cvesView) {
            return cves != null ? cves.error() : null;
        }
        return report != null && items.isEmpty() ? "Nothing to tell about Camel " + report.from() : null;
    }

    @Override
    public void onIntegrationChanged() {
        // loaded when the tab is shown (onTabSelected)
        clear();
        filter.reset();
    }

    private void clear() {
        load++;
        lastPid = null;
        loading = false;
        errorMessage = null;
        projectFiles = null;
        targets = List.of();
        report = null;
        items = List.of();
        // not kept for the next integration: it is only loaded when asked for
        cvesView = false;
        cvesLoading = false;
        cves = null;
        toFirstRow();
    }

    private void toFirstRow() {
        tableState.select(0);
        detailScroll = 0;
    }

    // ---- Load ----

    /** Makes the report for the target, or for the default one when null, on the background thread. */
    private void load(String target) {
        IntegrationInfo info = ctx.findSelectedIntegration();
        if (info == null || ctx.runner == null) {
            return;
        }
        loading = true;
        projectFiles = projectFiles(info);
        int current = ++load;
        ctx.backgroundExecutor.execute(() -> {
            Result result;
            try {
                result = info.phantom ? projectReport(Path.of(info.sourceDir), target) : report(info, target);
            } catch (Exception e) {
                result = new Result(List.of(), null, List.of(), "Error: " + e.getMessage());
            }
            Result r = result;
            ctx.runner.runOnRenderThread(() -> {
                if (current == load) {
                    show(r);
                }
            });
        });
    }

    /** Compares the CVEs of the releases up to the target of the report, on the background thread. */
    private void loadCves() {
        IntegrationInfo info = ctx.findSelectedIntegration();
        if (info == null || report == null || ctx.runner == null) {
            return;
        }
        cves = null;
        cvesLoading = true;
        UpgradeReport of = report;
        ctx.backgroundExecutor.execute(() -> {
            UpgradeCvesView.Result result;
            try {
                result = UpgradeCvesView.load(info, of);
            } catch (Exception e) {
                result = UpgradeCvesView.Result.failed("The CVEs could not be compared: " + e.getMessage());
            }
            UpgradeCvesView.Result r = result;
            ctx.runner.runOnRenderThread(() -> {
                // another target or integration can be selected by now
                if (of == report) {
                    showCves(r);
                }
            });
        });
    }

    /** Shows the result of a load of the CVEs. */
    void showCves(UpgradeCvesView.Result result) {
        cvesLoading = false;
        cves = result;
        if (cvesView) {
            toFirstRow();
        }
    }

    private void toggleCves() {
        if (report == null) {
            return;
        }
        cvesView = !cvesView;
        toFirstRow();
        // again when a server could not be reached the last time
        if (cvesView && !cvesLoading && (cves == null || !cves.isComplete())) {
            loadCves();
        }
    }

    /** What a load gives: the versions to upgrade to, and the report of one of them with its rows. */
    record Result(List<String> targets, UpgradeReport report, List<UpgradeItem> items, String error) {
    }

    private Result report(IntegrationInfo info, String target) {
        String from = info.camelVersion;
        if (from == null || Versions.lineOf(from) == null) {
            return new Result(List.of(), null, List.of(), "The Camel version of the integration is not known");
        }
        CamelCatalog catalog = ProjectOverviewAssist.catalog();
        UpgradeData d = data;
        if (d == null) {
            d = UpgradeData.of(catalog);
            data = d;
        }
        return report(from, target, VersionHelper.extractCamelVersion(), artifacts(info, catalog), catalog, d);
    }

    /** The report of an opened project, which is not running: from its pom.xml, application.properties and routes. */
    static Result projectReport(Path dir, String target) throws Exception {
        return projectReport(dir, target, VersionHelper.extractCamelVersion(), UpgradeTab::pom);
    }

    static Result projectReport(Path dir, String target, String cli, Function<MavenGav, Path> poms) throws Exception {
        ProjectUpgradeCheck check = new ProjectUpgradeCheck(dir, cli, poms, version -> {
            // the targets are releases that the catalog of the CLI has
            throw new IllegalArgumentException("Camel " + version + " is not known to this Camel CLI");
        });
        ProjectUpgradeCheck.InUse inUse = check.versionInUse().orElse(null);
        if (inUse == null) {
            return new Result(
                    List.of(), null, List.of(),
                    check.hasPom()
                            ? "No Camel version in the pom.xml, its parents and the BOMs it imports"
                            : "The project sets no Camel version: it runs with the one of the Camel CLI, " + cli);
        }
        List<String> targets = UpgradeTargets.of(inUse.version(), check.data().releases(), cli);
        String to = target != null && targets.contains(target) ? target : UpgradeTargets.defaultOf(targets, cli);
        UpgradeReport report
                = check.report(inUse.version(), to != null ? to : inUse.version(), LocalDate.now()).report();
        return new Result(targets, report, UpgradeItem.of(report), null);
    }

    // a pom of the Maven repositories, or null when they do not have it: the Camel version can be in a parent or a BOM
    private static Path pom(MavenGav gav) {
        try (MavenDownloaderImpl downloader = new MavenDownloaderImpl()) {
            downloader.build();
            return downloader.resolveArtifact(gav).getFile().toPath();
        } catch (Exception e) {
            return null;
        }
    }

    /** When the files with the Camel version of an opened project were changed, or null for a running integration. */
    private static String projectFiles(IntegrationInfo info) {
        if (info == null || !info.phantom || info.sourceDir == null) {
            return null;
        }
        Path dir = Path.of(info.sourceDir);
        return dir.resolve("pom.xml").toFile().lastModified() + ":"
               + dir.resolve("application.properties").toFile().lastModified();
    }

    static Result report(
            String from, String target, String cli, Set<String> artifacts, CamelCatalog catalog, UpgradeData data) {
        List<String> targets = UpgradeTargets.of(from, data.releases(), cli);
        String to = target != null && targets.contains(target) ? target : UpgradeTargets.defaultOf(targets, cli);
        UpgradeReport report
                = UpgradeReport.of(from, to != null ? to : from, artifacts, catalog, data, LocalDate.now());
        return new Result(targets, report, UpgradeItem.of(report), null);
    }

    /** The Camel artifacts the integration uses: of its endpoints, its dependencies, and its Maven project. */
    static Set<String> artifacts(IntegrationInfo info, CamelCatalog catalog) {
        Set<String> answer = new TreeSet<>();
        for (EndpointInfo ep : new ArrayList<>(info.endpoints)) {
            ComponentModel model = ep.component != null
                    ? catalog.componentModel(ep.component.toLowerCase(Locale.ROOT)) : null;
            if (model != null) {
                answer.add(model.getArtifactId());
            }
        }
        DependencyLoader.LoadResult loaded = DependencyLoader.loadDependencies(info);
        List<DependencyLoader.DepEntry> dependencies = loaded.entries();
        // camel run always adds the JARs of the Kamelets, also when no route uses one
        boolean kamelets = !"jbang".equals(loaded.source()) || answer.contains("camel-kamelet");
        dependencies.stream().filter(d -> d.isCamel() && !d.artifactId().endsWith("-bom"))
                .map(d -> ProjectArtifacts.artifactOf(d.artifactId()))
                .filter(a -> kamelets || !a.startsWith("camel-kamelet"))
                .forEach(answer::add);
        Path dir = FilesBrowser.resolveSourceDirectory(info);
        // a folder of camel run can have the routes of other integrations, so its files are only the last resort
        if (dir != null && (dependencies.isEmpty() || Files.isRegularFile(dir.resolve("pom.xml")))) {
            answer.addAll(ProjectArtifacts.of(dir, catalog));
        }
        return answer;
    }

    /** Shows the result of a load. */
    void show(Result result) {
        loading = false;
        targets = result.targets();
        report = result.report();
        items = result.items();
        errorMessage = result.error();
        cves = null;
        cvesLoading = false;
        toFirstRow();
        if (cvesView) {
            loadCves();
        }
    }

    // ---- Keys ----

    @Override
    public boolean handleKeyEvent(KeyEvent ke) {
        if (filter.handleKey(ke)) {
            return true;
        }
        if (ke.isChar('t')) {
            nextTarget(1);
            return true;
        }
        if (ke.isChar('T')) {
            nextTarget(-1);
            return true;
        }
        if (ke.isChar('c')) {
            toggleCves();
            return true;
        }
        if (ke.isChar('a') && !cvesView) {
            all = !all;
            toFirstRow();
            return true;
        }
        return super.handleKeyEvent(ke);
    }

    private void nextTarget(int step) {
        if (report == null || targets.size() < 2) {
            return;
        }
        load(targets.get(Math.floorMod(targets.indexOf(report.to()) + step, targets.size())));
    }

    @Override
    protected boolean handleTabKeyEvent(KeyEvent ke) {
        if (ke.isKey(KeyCode.F8) && ke.hasShift()) {
            if (canAskAi()) {
                ctx.askAiCallback.ask(UpgradeAiPrompt.of(ctx.findSelectedIntegration(), report, cves));
            }
            return true;
        }
        if (ke.isPageUp() || ke.isKey(KeyCode.PAGE_UP)) {
            scrollDetail(-10);
            return true;
        }
        if (ke.isPageDown() || ke.isKey(KeyCode.PAGE_DOWN)) {
            scrollDetail(10);
            return true;
        }
        return false;
    }

    private boolean canAskAi() {
        return ctx.askAiCallback != null && report != null && !targets.isEmpty();
    }

    @Override
    public boolean isTextInputActive() {
        return filter.isEditing();
    }

    @Override
    public boolean handlePaste(String text) {
        return filter.handlePaste(text);
    }

    @Override
    public boolean setFilter(String term) {
        filter.setTerm(term);
        return true;
    }

    @Override
    public boolean handleEscape() {
        if (filter.handleEscape()) {
            return true;
        }
        if (cvesView) {
            toggleCves();
            return true;
        }
        return false;
    }

    @Override
    protected void rowClicked() {
        detailScroll = 0;
    }

    @Override
    protected void scrollDetail(int lines) {
        detailScroll = Math.max(0, detailScroll + lines);
    }

    @Override
    public void navigateUp() {
        super.navigateUp();
        detailScroll = 0;
    }

    @Override
    public void navigateDown() {
        super.navigateDown();
        detailScroll = 0;
    }

    // ---- Rows ----

    /** The rows of the view on screen: of the report, or of the CVEs. */
    private List<UpgradeItem> items() {
        if (!cvesView) {
            return items;
        }
        return cves != null ? cves.items() : List.of();
    }

    /** The rows the filter lets through, in the order of the sort. */
    List<UpgradeItem> visibleItems() {
        String term = filter.term() != null ? filter.term().toLowerCase(Locale.ROOT) : null;
        List<UpgradeItem> answer = new ArrayList<>();
        for (UpgradeItem item : items()) {
            if ((all || !isHidden(item)) && (term == null || item.matches(term))) {
                answer.add(item);
            }
        }
        // the report has the most important ones first
        Comparator<UpgradeItem> order = switch (sort) {
            case "release" -> (a, b) -> compareRelease(a.release(), b.release());
            case "about" -> Comparator.comparing(UpgradeItem::about, String.CASE_INSENSITIVE_ORDER);
            default -> null;
        };
        if (order != null) {
            answer.sort(order);
        }
        return sortReversed ? answer.reversed() : answer;
    }

    private static int compareRelease(String a, String b) {
        return a.isEmpty() || b.isEmpty() ? a.compareTo(b) : Versions.compare(a, b);
    }

    /** The notes about Camel itself that are not breaking are only listed with a. */
    private static boolean isHidden(UpgradeItem item) {
        return item.group() == UpgradeItem.Group.CAMEL && !"breaking".equals(item.impact());
    }

    private UpgradeItem selectedItem() {
        List<UpgradeItem> visible = visibleItems();
        Integer sel = tableState.selected();
        return sel != null && sel >= 0 && sel < visible.size() ? visible.get(sel) : null;
    }

    // ---- Drawing ----

    @Override
    protected void renderContent(Frame frame, Rect area, IntegrationInfo info) {
        if (errorMessage != null || report == null) {
            Span message = errorMessage != null
                    ? Span.styled("  " + errorMessage, Theme.error())
                    : Span.styled("  Checking the upgrade...", Style.EMPTY.dim());
            frame.renderWidget(Paragraph.builder().text(Text.from(Line.from(message))).block(block(" Upgrade ")).build(),
                    area);
            return;
        }
        List<Rect> chunks = Layout.vertical()
                .constraints(
                        Constraint.length(cvesView
                                ? Math.min(UpgradeCvesView.height(cves), Math.max(3, area.height() / 2)) : SUMMARY_HEIGHT),
                        Constraint.fill(), Constraint.percentage(cvesView ? 30 : 45))
                .split(area);
        if (cvesView) {
            UpgradeCvesView.render(frame, chunks.get(0), cves, block(summaryTitle()));
        } else {
            frame.renderWidget(
                    Paragraph.builder().text(Text.from(summary().toArray(Line[]::new))).block(block(summaryTitle())).build(),
                    chunks.get(0));
        }
        renderTable(frame, chunks.get(1));
        renderDetail(frame, chunks.get(2));
    }

    private static Block block(String title) {
        return Block.builder().borderType(BorderType.ROUNDED).borders(Borders.ALL).title(title).build();
    }

    private String summaryTitle() {
        String name = cvesView ? " Upgrade CVEs " : " Upgrade ";
        if (targets.isEmpty()) {
            return name;
        }
        return name + report.from() + " " + TuiIcons.KEY_RIGHT + " " + report.to() + " (" +
               (targets.indexOf(report.to()) + 1) + " of " + targets.size() + ")" + (loading || cvesLoading ? " ..." : "")
               + " ";
    }

    private List<Line> summary() {
        List<Line> lines = new ArrayList<>();
        boolean eol = report.release().eolPassed();
        lines.add(Line.from(Span.styled(" " + report.release().summary(), eol ? Theme.error() : Style.EMPTY)));
        if (targets.isEmpty()) {
            lines.add(Line.from(Span.styled(" No newer Camel release is known to this Camel CLI", Theme.success())));
        } else if (report.needsNewerJava()) {
            lines.add(Line.from(Span.styled(" Camel " + report.to() + " needs Java " + report.javaTo() + " or newer (Camel "
                                            + report.from() + ": Java " + report.javaFrom() + ")",
                    Theme.warning())));
        } else {
            lines.add(Line.from(Span.styled(" The same Java version as before is enough", Style.EMPTY.dim())));
        }
        long fixed = report.advisories().stream().filter(a -> a.fixed()).count();
        List<Span> spans = new ArrayList<>();
        spans.add(Span.raw(" Security advisories: "));
        count(spans, report.advisories().size(), "", Theme.error());
        if (!report.advisories().isEmpty() && !targets.isEmpty()) {
            spans.add(Span.styled(" (fixed: " + fixed + ")", Style.EMPTY.dim()));
        }
        spans.add(Span.raw(" · Components: "));
        count(spans, report.components().stream().filter(c -> c.removed()).count(), " removed, ", Theme.error());
        count(spans, report.components().stream().filter(c -> !c.removed()).count(), " deprecated", Theme.warning());
        lines.add(Line.from(spans));
        spans = new ArrayList<>();
        spans.add(Span.raw(" Notes about what it uses: "));
        count(spans, notes(UpgradeItem.Group.NOTE, true), " breaking, ", Theme.warning());
        count(spans, notes(UpgradeItem.Group.NOTE, false), " other", Style.EMPTY);
        spans.add(Span.raw(" · Notes about Camel itself: "));
        count(spans, notes(UpgradeItem.Group.CAMEL, true), " breaking, ", Theme.warning());
        count(spans, notes(UpgradeItem.Group.CAMEL, false), " other", Style.EMPTY);
        lines.add(Line.from(spans));
        return lines;
    }

    private long notes(UpgradeItem.Group group, boolean breaking) {
        return items.stream().filter(i -> i.group() == group && breaking == "breaking".equals(i.impact())).count();
    }

    private static void count(List<Span> spans, long count, String what, Style style) {
        spans.add(Span.styled(String.valueOf(count), count > 0 ? style.bold() : Style.EMPTY.dim()));
        spans.add(Span.styled(what, Style.EMPTY.dim()));
    }

    private void renderTable(Frame frame, Rect area) {
        List<UpgradeItem> visible = visibleItems();
        List<Row> rows = new ArrayList<>();
        for (UpgradeItem item : visible) {
            rows.add(Row.from(
                    Cell.from(Span.styled(impactLabel(item), impactStyle(item))),
                    Cell.from(item.release()),
                    Cell.from(Span.styled(item.about(), Style.EMPTY.fg(Theme.accent()))),
                    Cell.from(item.title())));
        }
        if (rows.isEmpty()) {
            rows.add(emptyRow(emptyText(), 4, 3));
        }
        Table table = Table.builder()
                .rows(rows)
                .header(Row.from(
                        Cell.from(Span.styled(sortLabel("IMPACT", "impact"), sortStyle("impact"))),
                        Cell.from(Span.styled(sortLabel("RELEASE", "release"), sortStyle("release"))),
                        Cell.from(Span.styled(sortLabel("ABOUT", "about"), sortStyle("about"))),
                        Cell.from(Span.styled("NOTE", Style.EMPTY.dim()))))
                .widths(Constraint.length(17), Constraint.length(9), Constraint.percentage(cvesView ? 32 : 22),
                        Constraint.fill())
                .highlightStyle(Theme.selectionBg())
                .highlightSpacing(Table.HighlightSpacing.ALWAYS)
                .block(block(tableTitle(visible.size())))
                .build();
        lastTableArea = area;
        frame.renderStatefulWidget(table, area, tableState);
        renderScrollbar(frame, table, visible.size());
    }

    private String emptyText() {
        if (!items().isEmpty()) {
            return "No matching rows";
        }
        if (cvesView) {
            return cves == null ? "Loading..." : cves.error() != null ? "" : "No known CVEs";
        }
        return "Nothing to tell";
    }

    private String tableTitle(int visible) {
        StringBuilder sb = new StringBuilder(" ").append(visible).append(" of ").append(items().size());
        if (filter.term() != null) {
            sb.append(" filter: ").append(filter.term());
        }
        long hidden = all ? 0 : items().stream().filter(UpgradeTab::isHidden).count();
        if (hidden > 0) {
            sb.append(" - ").append(hidden).append(" about Camel itself are not breaking (a to list)");
        }
        return sb.append(' ').toString();
    }

    static String impactLabel(UpgradeItem item) {
        return switch (item.group()) {
            case SECURITY -> "security " + item.impact();
            case MISSING -> "not in target";
            default -> item.impact();
        };
    }

    private static Style impactStyle(UpgradeItem item) {
        if (item.group() == UpgradeItem.Group.SECURITY) {
            return CveAuditTab.severityStyle(item.impact().toUpperCase(Locale.ROOT));
        }
        if (item.group() == UpgradeItem.Group.CVE) {
            // the ones that the upgrade fixes are the good news
            return item.impact().endsWith(" fixed")
                    ? Theme.success() : CveAuditTab.severityStyle(item.impact().split(" ")[0].toUpperCase(Locale.ROOT));
        }
        return switch (item.impact()) {
            case "removed", "breaking" -> Theme.error();
            case "deprecated", "deprecation", "behavior", "major step" -> Theme.warning();
            default -> Style.EMPTY.dim();
        };
    }

    private void renderDetail(Frame frame, Rect area) {
        lastDetailArea = area;
        UpgradeItem item = selectedItem();
        if (item == null) {
            frame.renderWidget(
                    Paragraph.builder().text(Text.from(Line.from(Span.styled(" Select a row", Style.EMPTY.dim()))))
                            .block(block(" Details ")).build(),
                    area);
            return;
        }
        frame.renderWidget(
                MarkdownView.builder()
                        .source(item.detail())
                        .scroll(detailScroll)
                        .block(block(" " + item.about() + " "))
                        .styles(Theme.markdownStyles())
                        .syntaxTheme(Theme.syntaxTheme())
                        .build(),
                area);
    }

    @Override
    public void renderFooter(List<Span> spans) {
        if (filter.renderEditingFooter(spans)) {
            return;
        }
        hint(spans, "Esc", cvesView && filter.term() == null ? "report" : filter.escapeLabel());
        hint(spans, "t", "target");
        hint(spans, "c", cvesView ? "report" : "CVEs");
        if (!cvesView) {
            hint(spans, "a", all ? "less" : "all");
        }
        filter.renderHint(spans);
        hintLast(spans, "s", "sort");
    }

    @Override
    public void renderFKeyHints(List<Span> spans) {
        if (canAskAi()) {
            hint(spans, "Shift+F8", "plan with AI");
        }
    }

    // ---- MCP and help ----

    @Override
    public SelectionContext getSelectionContext() {
        List<String> titles = visibleItems().stream().map(UpgradeItem::title).toList();
        if (titles.isEmpty()) {
            return null;
        }
        Integer sel = tableState.selected();
        return new SelectionContext("table", titles, sel != null ? sel : -1, titles.size(), "Upgrade");
    }

    @Override
    public String description() {
        return "What an upgrade to a newer Camel version brings: security fixes, removed components, upgrade notes";
    }

    @Override
    public String getHelpText() {
        return DocHelper.loadHelpText("upgrade");
    }

    @Override
    public JsonObject getTableDataAsJson() {
        if (report == null || cvesView && cves == null) {
            return null;
        }
        JsonObject result = new JsonObject();
        result.put("tab", "Upgrade");
        result.put("from", report.from());
        result.put("to", report.to());
        result.put("targets", new JsonArray(targets));
        result.put("release", report.release().toJson());
        if (report.needsNewerJava()) {
            result.put("needsJava", report.javaTo());
        }
        result.put("artifacts", new JsonArray(report.artifacts()));
        if (filter.term() != null) {
            result.put("filter", filter.term());
        }
        if (cvesView && cves.cves() != null) {
            result.put("view", "cves");
            JsonObject compared = cves.cves().toJson();
            for (String key : List.of("runtime", "releases", "withoutLibraries", "versionFromProject", "managedBy")) {
                if (compared.containsKey(key)) {
                    result.put(key, compared.get(key));
                }
            }
        }
        JsonArray rows = new JsonArray();
        for (UpgradeItem item : visibleItems()) {
            JsonObject row = new JsonObject();
            row.put("impact", impactLabel(item));
            row.put("release", item.release());
            row.put("about", item.about());
            row.put("title", item.title());
            rows.add(row);
        }
        result.put("rows", rows);
        result.put("totalRows", rows.size());
        Integer sel = tableState.selected();
        result.put("selectedIndex", sel != null ? sel : -1);
        UpgradeItem selected = selectedItem();
        if (selected != null) {
            result.put("selectedText", selected.detail());
        }
        return result;
    }
}
