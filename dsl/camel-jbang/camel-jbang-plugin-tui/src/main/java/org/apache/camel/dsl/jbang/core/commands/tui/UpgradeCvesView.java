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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.tamboui.layout.Constraint;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Overflow;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import dev.tamboui.text.Text;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.paragraph.Paragraph;
import dev.tamboui.widgets.table.Cell;
import dev.tamboui.widgets.table.Row;
import dev.tamboui.widgets.table.Table;
import dev.tamboui.widgets.table.TableState;
import org.apache.camel.catalog.cve.CveScan;
import org.apache.camel.catalog.cve.Dependency;
import org.apache.camel.catalog.cve.OsvClient;
import org.apache.camel.catalog.cve.VulnerabilitySource;
import org.apache.camel.dsl.jbang.core.commands.update.ProjectUpgradeCheck;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeCves;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeCves.Release;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeLibraries;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.tooling.maven.MavenDownloaderImpl;

/**
 * The CVEs view of the Upgrade tab: the known vulnerabilities of Camel and of the third-party libraries that it brings,
 * in the version in use, the releases on the way and the target, as {@code camel update check --cves} tells them, and
 * the libraries that take a major step (CAMEL-29043). It is only loaded when asked for: it reads the libraries of each
 * release from the Maven repositories.
 */
final class UpgradeCvesView {

    /** The libraries without a look at their vulnerabilities, which are known already. */
    private static final VulnerabilitySource NOT_LOOKED_UP = new VulnerabilitySource() {
        @Override
        public Map<String, List<OsvClient.Vulnerability>> queryBatch(List<Dependency> entries) {
            return Map.of();
        }

        @Override
        public String lastError() {
            return null;
        }
    };

    private UpgradeCvesView() {
    }

    /** What a load gives: the comparison with its rows, or why there is none. */
    record Result(UpgradeCves cves, UpgradeLibraries libraries, List<UpgradeItem> items, String error) {

        static Result of(UpgradeCves cves, UpgradeLibraries libraries) {
            return new Result(cves, libraries, UpgradeItem.of(cves, libraries), null);
        }

        static Result failed(String error) {
            return new Result(null, null, List.of(), error);
        }

        /** Whether the libraries are part of it: they can be missing because a server could not be reached. */
        boolean isComplete() {
            return error == null && cves.withoutLibs() == null;
        }
    }

    // ---- Load ----

    /** Compares the releases, on the background thread. */
    static Result load(IntegrationInfo info, UpgradeReport report) throws Exception {
        try (MavenDownloaderImpl downloader = new MavenDownloaderImpl()) {
            downloader.build();
            return load(check(info, report, downloader), report,
                    new ProjectUpgradeCheck.Sources(downloader, TuiSettings.vulnerabilitySource()));
        }
    }

    static Result load(ProjectUpgradeCheck check, UpgradeReport report, ProjectUpgradeCheck.Sources sources) {
        UpgradeCves cves
                = check.cves(new ProjectUpgradeCheck.Result(report, null, check.data()), List.of(), sources);
        return Result.of(cves, check.libraries(report,
                new ProjectUpgradeCheck.Sources(sources.downloader(), NOT_LOOKED_UP, sources.platforms())));
    }

    /** From the files of the project, or for a running integration without a pom.xml from what it uses. */
    static ProjectUpgradeCheck check(IntegrationInfo info, UpgradeReport report, MavenDownloaderImpl downloader)
            throws Exception {
        String cli = VersionHelper.extractCamelVersion();
        ProjectUpgradeCheck.CatalogSource catalogs = version -> {
            // the targets are releases that the catalog of the CLI has
            throw new IllegalArgumentException("Camel " + version + " is not known to this Camel CLI");
        };
        Path dir = info.phantom ? Path.of(info.sourceDir) : FilesBrowser.resolveSourceDirectory(info);
        if (dir != null && (info.phantom || Files.isRegularFile(dir.resolve("pom.xml")))) {
            return new ProjectUpgradeCheck(dir, cli, ProjectUpgradeCheck.poms(() -> downloader), catalogs);
        }
        return new ProjectUpgradeCheck(report.artifacts(), runtime(info), info.platformVersion, cli, catalogs);
    }

    static String runtime(IntegrationInfo info) {
        if ("Spring Boot".equals(info.platform)) {
            return "spring-boot";
        }
        return "Quarkus".equals(info.platform) ? "quarkus" : "main";
    }

    // ---- Drawing ----

    /** How many lines the numbers of the releases take, with their border and the note. */
    static int height(Result result) {
        return result == null || result.error() != null
                ? 3 : result.cves().releases().size() + 3 + (note(result) != null ? 2 : 0);
    }

    /** Draws the numbers of each release. */
    static void render(Frame frame, Rect area, Result result, Block block) {
        if (result == null || result.error() != null) {
            Span message = result == null
                    ? Span.styled(" Reading the libraries of each release from the Maven repositories, and their CVEs from OSV"
                                  + " (this can take a minute)...",
                            Style.EMPTY.dim())
                    : Span.styled(" " + result.error(), Theme.error());
            frame.renderWidget(Paragraph.builder().text(Text.from(Line.from(message))).block(block).build(), area);
            return;
        }
        UpgradeCves cves = result.cves();
        boolean libraries = cves.withoutLibs() == null;
        boolean runtime = cves.runtime() != null && libraries;
        List<String> severities = CveScan.SEVERITY_ORDER.stream()
                .filter(s -> cves.releases().stream().anyMatch(r -> r.bySeverity().get(s) > 0)).toList();

        List<Cell> header = new ArrayList<>();
        List<Constraint> widths = new ArrayList<>();
        column(header, widths, "RELEASE", 12);
        if (runtime) {
            column(header, widths, cves.runtime().toUpperCase(Locale.ROOT), 13);
        }
        column(header, widths, "CVES", 6);
        column(header, widths, "CAMEL", 7);
        if (libraries) {
            column(header, widths, "LIBRARIES", 11);
        }
        severities.forEach(s -> column(header, widths, s, 10));

        List<Row> rows = new ArrayList<>();
        for (Release r : cves.releases()) {
            List<Cell> cells = new ArrayList<>();
            cells.add(Cell.from(Span.styled(" " + r.version(), Style.EMPTY.bold())));
            if (runtime) {
                cells.add(Cell.from(r.runtime() != null ? r.runtime() : ""));
            }
            cells.add(Cell.from(Span.styled(String.valueOf(r.total()),
                    r.total() == 0 ? Theme.success().bold() : Style.EMPTY.bold())));
            cells.add(number(r.camel(), Style.EMPTY));
            if (libraries) {
                cells.add(number(r.libraries(), Style.EMPTY));
            }
            severities.forEach(s -> cells.add(number(r.bySeverity().get(s), CveAuditTab.severityStyle(s))));
            rows.add(Row.from(cells.toArray(Cell[]::new)));
        }

        Rect inner = block.inner(area);
        frame.renderWidget(block, area);
        String note = note(result);
        int noteHeight = note != null ? Math.min(2, Math.max(0, inner.height() - 2)) : 0;
        frame.renderStatefulWidget(
                Table.builder().rows(rows).header(Row.from(header.toArray(Cell[]::new)))
                        .widths(widths.toArray(Constraint[]::new)).build(),
                new Rect(inner.x(), inner.y(), inner.width(), inner.height() - noteHeight), new TableState());
        if (noteHeight > 0) {
            frame.renderWidget(
                    Paragraph.builder().overflow(Overflow.WRAP_WORD)
                            .text(Text.from(Line.from(Span.styled(" " + note,
                                    libraries ? Style.EMPTY.dim() : Theme.warning()))))
                            .build(),
                    new Rect(inner.x(), inner.y() + inner.height() - noteHeight, inner.width(), noteHeight));
        }
    }

    private static void column(List<Cell> header, List<Constraint> widths, String name, int width) {
        header.add(Cell.from(Span.styled(header.isEmpty() ? " " + name : name, Style.EMPTY.dim())));
        widths.add(Constraint.length(width));
    }

    private static Cell number(int n, Style style) {
        return Cell.from(Span.styled(String.valueOf(n), n > 0 ? style : Style.EMPTY.dim()));
    }

    /** What the numbers do not have, or null. */
    static String note(Result result) {
        UpgradeCves cves = result.cves();
        if (cves.withoutLibs() != null) {
            return "Only the CVEs of Camel itself. " + cves.withoutLibs();
        }
        List<String> parts = new ArrayList<>();
        if (!cves.pinned().isEmpty()) {
            parts.add("Left out, as the project gives them a version: " + String.join(", ", cves.pinned()) + ".");
        }
        if (!cves.managedBy().isEmpty()) {
            parts.add("The project can use other versions, from " + String.join(", ", cves.managedBy()) + ".");
        }
        return parts.isEmpty() ? null : String.join(" ", parts);
    }
}
