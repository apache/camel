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
package org.apache.camel.dsl.jbang.core.commands.update;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

import com.github.freva.asciitable.AsciiTable;
import com.github.freva.asciitable.Column;
import com.github.freva.asciitable.ColumnData;
import com.github.freva.asciitable.HorizontalAlign;
import com.github.freva.asciitable.OverflowBehaviour;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.cve.CveFinding;
import org.apache.camel.catalog.cve.CveScan;
import org.apache.camel.catalog.cve.OsvClient;
import org.apache.camel.catalog.cve.VulnerabilitySource;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.commands.MavenResolverMixin;
import org.apache.camel.dsl.jbang.core.commands.update.ProjectUpgradeCheck.InUse;
import org.apache.camel.dsl.jbang.core.common.CamelTableColumns;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.dsl.jbang.core.common.OsvProxy;
import org.apache.camel.dsl.jbang.core.common.TerminalWidthHelper;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeCves;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeLibraries;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Advisory;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Note;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.dsl.jbang.run.common.CatalogLoader;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.tooling.maven.MavenDownloader;
import org.apache.camel.tooling.maven.MavenDownloaderImpl;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.model.UpgradeGuideEntryModel;
import org.apache.camel.util.json.JsonObject;

/**
 * Tells what an upgrade of a project to a newer Camel version brings, before {@code camel update run} changes it: the
 * release in use, the security advisories the upgrade fixes, the components that are gone, and the notes of the upgrade
 * guides about what the project uses. It only reads the project, from its sources and its pom.xml.
 */
@CommandDefinition(name = "check",
                   description = "Check what an update of a Camel project to a newer version brings, without changing the project",
                   generateHelp = true, sortOptions = true,
                   footer = {
                           "Exits 1 when --fail-on finds something, so a CI job fails.",
                           "",
                           "Examples:",
                           "  camel update check",
                           "  camel update check 4.22.3",
                           "  camel update check 4.24.0 --from=4.18.2 --all",
                           "  camel update check --libraries",
                           "  camel update check 4.18.6 --cves",
                           "  camel update check 4.18.6 --cve-id=CVE-2026-54512,CVE-2026-42584",
                           "  camel update check --fail-on=security",
                           "  camel update check --json --details" })
public class UpdateCheck extends CamelCommand {

    // the widest column of the artifacts of a vulnerability
    private static final int MAX_AFFECTS = 45;

    private static final List<String> FAIL_ON = List.of("security", "eol", "any", "none");

    @Argument(paramLabel = "version",
              description = "The Camel version to update to, such as 4.22.3, or 4.22 for its newest known release."
                            + " The default is the Camel version of the Camel CLI.")
    String version;

    @Option(name = "from",
            description = "The Camel version in use. By default it is read from the pom.xml, or from"
                          + " camel.jbang.camel-version in application.properties.")
    String from;

    @Option(name = "all", hasValue = false,
            description = "Lists all the notes about Camel itself (such as camel-core), not only the breaking changes")
    boolean all;

    @Option(name = "details", hasValue = false, description = "Prints the whole text of the notes, with their links")
    boolean details;

    @Option(name = "libraries", hasValue = false,
            description = "Also compares the third-party libraries that the Camel components bring: those that take a major"
                          + " step, and their known vulnerabilities (CVEs) that the update fixes. Reads the POMs of both"
                          + " Camel versions from the Maven repositories, and sends the names and versions of the libraries"
                          + " to OSV.dev")
    boolean libraries;

    @Option(name = "cves", hasValue = false,
            description = "Only the known vulnerabilities (CVEs) before and after the update, of Camel and of the third-party"
                          + " libraries that its components bring: how many each release up to the new version has, and"
                          + " which release fixes them. Looks them up as --libraries does")
    boolean cves;

    @Option(name = "cve-id",
            description = "As --cves, for these CVEs only (Use commas to separate multiple CVEs)")
    String cveId;

    @Option(name = "json", hasValue = false, description = "Output in JSON Format")
    boolean json;

    @Option(name = "fail-on", defaultValue = "none",
            description = "Exits 1 when the Camel version in use has a security advisory for what the project uses"
                          + " (security), is past its end of life (eol), or either of them (any)")
    String failOn = "none";

    @Mixin
    MavenResolverMixin mavenResolver;

    // the directory of the project to check
    Path projectDir = Path.of(".");

    @Override
    public Integer doCall() throws Exception {
        failOn = failOn.toLowerCase(Locale.ROOT);
        if (!FAIL_ON.contains(failOn)) {
            throw CliException.usage("--fail-on must be one of " + String.join(", ", FAIL_ON) + ", was: " + failOn);
        }
        List<String> ids = cveId == null
                ? List.of() : Arrays.stream(cveId.split(",")).map(String::trim)
                        .filter(s -> !s.isEmpty()).toList();
        boolean onlyCves = cves || !ids.isEmpty();
        if ((libraries || onlyCves) && !mavenResolver.download()) {
            throw CliException.usage((onlyCves ? "--cves" : "--libraries")
                                     + " reads the Maven repositories: it cannot be used with --download=false");
        }
        ProjectUpgradeCheck check = new ProjectUpgradeCheck(
                projectDir, cliCamelVersion(), this::pom, this::loadCatalog);
        InUse inUse = versionInUse(check);
        String to = target(check);
        if (Versions.compare(inUse.version(), to) > 0) {
            throw CliException.failure("The project uses Camel " + inUse.version() + " (" + inUse.where()
                                       + "), which is newer than " + to
                                       + (version == null ? ", the version of this Camel CLI" : "")
                                       + ": give a newer version to update to");
        }

        ProjectUpgradeCheck.Result result = check.report(inUse.version(), to, today());
        UpgradeReport report = result.report();
        String warning = result.warning();
        if (onlyCves) {
            boolean failed = failed(report);
            UpgradeCves found = check.cves(result, ids, sources());
            if (json) {
                JsonObject doc = new JsonObject();
                doc.put("from", report.from());
                doc.put("to", report.to());
                doc.put("versionFrom", inUse.where());
                doc.put("failOn", failOn);
                doc.put("failed", failed);
                doc.put("cves", found.toJson());
                JsonOutput.print(printer(), doc);
            } else {
                printCves(found, report, inUse);
            }
            return failed ? CliExitCode.FAILURE : CliExitCode.OK;
        }
        UpgradeLibraries compared = libraries ? check.libraries(report, sources()) : null;
        boolean failed = failed(report);
        if (json) {
            JsonObject doc = report.toJson(details);
            doc.put("versionFrom", inUse.where());
            if (compared != null) {
                doc.put("libraries", compared.toJson());
            }
            doc.put("failOn", failOn);
            doc.put("failed", failed);
            String hint = hint(report, inUse);
            if (hint != null) {
                doc.put("hint", hint);
            }
            if (warning != null) {
                doc.put("warning", warning);
            }
            JsonOutput.print(printer(), doc);
        } else {
            if (warning != null) {
                printer().printWarn(warning);
            }
            print(report, inUse);
            if (compared != null) {
                printLibraries(compared, report);
            }
            String hint = hint(report, inUse);
            if (hint != null) {
                printer().println();
                printer().println(hint);
            }
            if (check.hasPom() && !inUse.version().equals(to)) {
                String runtime = "main".equals(check.runtime()) ? "" : " --runtime=" + check.runtime();
                printer().printTip("camel update run " + to + runtime
                                   + " --dry-run shows what the update recipes change");
            }
        }
        return failed ? CliExitCode.FAILURE : CliExitCode.OK;
    }

    /** What to do with the notes, or why there are none; null when there is nothing to say. */
    private static String hint(UpgradeReport report, InUse inUse) {
        if (report.from().equals(report.to())) {
            return "--from".equals(inUse.where())
                    ? null
                    : "Was the version changed as part of an update? Then give the version before it with --from, for the"
                      + " notes of the update.";
        }
        return report.notes().isEmpty() ? null : UpgradeReport.TESTS_HINT;
    }

    private boolean failed(UpgradeReport report) {
        boolean security = !report.advisories().isEmpty();
        boolean eol = report.release() != null && report.release().eolPassed();
        return switch (failOn) {
            case "security" -> security;
            case "eol" -> eol;
            case "any" -> security || eol;
            default -> false;
        };
    }

    /** The Camel version in use: the given one, else the one of the project. */
    private InUse versionInUse(ProjectUpgradeCheck check) {
        if (from != null && !from.isBlank()) {
            return new InUse(check.firstRelease(checked("--from", from)), "--from");
        }
        return check.versionInUse().orElseThrow(() -> CliException.usage(check.hasPom()
                ? "Cannot find a Camel version in the pom.xml, its parents and the BOMs it imports: give it with --from,"
                  + " such as --from=4.18.2"
                : "Cannot find the Camel version in use, as there is no pom.xml and no "
                  + CamelJBangConstants.CAMEL_VERSION
                  + " in application.properties: give it with --from, such as --from=4.18.2"));
    }

    /** The version to update to: by default the one of camel update run. */
    private String target(ProjectUpgradeCheck check) {
        if (version == null || version.isBlank()) {
            version = null;
            String cli = cliCamelVersion();
            if (cli == null || cli.isBlank() || cli.contains("SNAPSHOT")) {
                throw CliException.usage("This Camel CLI is " + (cli == null || cli.isBlank() ? "of an unknown version" : cli)
                                         + ", not a release: give the version to update to, such as camel update check"
                                         + " 4.22.3");
            }
            return cli.trim();
        }
        return check.release(checked("The version to update to", version));
    }

    private static String checked(String what, String value) {
        if (!ProjectUpgradeCheck.isVersion(value)) {
            throw CliException.usage(what + " must be a Camel version, such as 4.22.3, was: " + value);
        }
        return value.trim();
    }

    /** A pom in the Maven repositories, or null when they do not have it. */
    protected Path pom(MavenGav gav) {
        return ProjectUpgradeCheck.poms(mavenResolver::downloader).apply(gav);
    }

    /** The catalog of a version that this Camel CLI does not know. */
    protected CamelCatalog loadCatalog(String version) {
        try {
            return CatalogLoader.loadCatalog(mavenResolver.repos(), version, mavenResolver.download());
        } catch (Exception e) {
            // not the message of the exception, which lists the repository URLs: they can have credentials
            if (CatalogLoader.isArtifactNotFound(e)) {
                throw CliException.notFound("Camel " + version + " is not a release: the Maven repositories do not have it");
            }
            throw CliException.failure("This Camel CLI does not know Camel " + version + ", and cannot download its catalog"
                                       + (mavenResolver.download() ? "" : " with --download=false"));
        }
    }

    /** Where the libraries and their known vulnerabilities come from. */
    protected ProjectUpgradeCheck.Sources sources() {
        return new ProjectUpgradeCheck.Sources(downloader(), vulnerabilities());
    }

    /** The Maven repositories that the libraries are read from. */
    protected MavenDownloader downloader() {
        return mavenResolver.downloader();
    }

    /** Where the known vulnerabilities of the libraries come from. */
    protected VulnerabilitySource vulnerabilities() {
        return new OsvClient(
                OsvProxy.resolve(downloader() instanceof MavenDownloaderImpl impl ? impl : null, System.getenv()));
    }

    /** The Camel version of the Camel CLI, or null when it cannot be determined. */
    protected String cliCamelVersion() {
        return VersionHelper.extractCamelVersion();
    }

    /** The date to compare the end of life of a release with. */
    protected LocalDate today() {
        return LocalDate.now();
    }

    private void print(UpgradeReport report, InUse inUse) {
        printer().println(report.release().summary());
        if (report.from().equals(report.to())) {
            printer().println("The project already uses Camel " + report.to() + " (" + inUse.where() + ")");
        } else {
            printer().println("Update from " + report.from() + " (" + inUse.where() + ") to " + report.to());
        }
        if (report.needsNewerJava()) {
            printer().println("Camel " + report.to() + " needs Java " + report.javaTo() + " or newer (Camel "
                              + report.from() + ": Java " + report.javaFrom() + ")");
        }
        printer().println(report.artifacts().isEmpty()
                ? "No Camel components found in the project"
                : "Uses: " + String.join(", ", report.artifacts()));

        printAdvisories(report);
        if (!report.components().isEmpty()) {
            title("Removed or deprecated");
            for (UpgradeReport.Component c : report.components()) {
                printer().println("  " + c.artifact() + (c.removed()
                        ? " was removed in " + c.since()
                        : " is deprecated" + (c.since() != null ? " since " + c.since() : "")));
            }
        }
        if (report.from().equals(report.to())) {
            return;
        }

        List<Note> own = report.notes().stream().filter(n -> !n.camel()).toList();
        title("Notes for what the project uses" + counts(own));
        printNotes(own, "None");
        List<Note> camel = report.notes().stream().filter(Note::camel).toList();
        title("Notes for Camel itself" + counts(camel));
        List<Note> listed = all ? camel : camel.stream().filter(n -> "breaking".equals(n.impact())).toList();
        printNotes(listed, camel.isEmpty() ? "None" : "No breaking changes");
        if (listed.size() < camel.size()) {
            printer().println("  " + (camel.size() - listed.size()) + " more that are not breaking: list them with --all");
        }
        if (!report.missing().isEmpty()) {
            title("In " + report.from() + ", but not yet in " + report.to());
            printNotes(report.missing(), "None");
        }
        int other = report.total() - report.notes().size();
        if (other > 0) {
            printer().println();
            printer().println(other + " notes about components that were not found in the project are left out");
        }
    }

    private void printCves(UpgradeCves found, UpgradeReport report, InUse inUse) {
        printer().println("Known vulnerabilities from Camel " + report.from() + " (" + inUse.where() + ") to " + report.to());
        printer().println();
        List<ColumnData<UpgradeCves.Release>> data = new ArrayList<>();
        data.add(new Column().header("RELEASE").dataAlign(HorizontalAlign.LEFT).with(UpgradeCves.Release::version));
        if (found.runtime() != null && found.withoutLibs() == null) {
            data.add(new Column().header(found.runtime().toUpperCase(Locale.ROOT)).dataAlign(HorizontalAlign.LEFT)
                    .with(UpgradeCves.Release::runtime));
        }
        data.add(number("CVES", UpgradeCves.Release::total));
        data.add(number("CAMEL", UpgradeCves.Release::camel));
        if (found.withoutLibs() == null) {
            data.add(number("LIBRARIES", UpgradeCves.Release::libraries));
        }
        for (String severity : CveScan.SEVERITY_ORDER) {
            if (found.releases().stream().anyMatch(r -> r.bySeverity().get(severity) > 0)) {
                data.add(number(severity, r -> r.bySeverity().get(severity)));
            }
        }
        printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, found.releases(), data));
        if (found.withoutLibs() != null) {
            printer().println();
            printer().println("Only the CVEs of Camel itself. " + found.withoutLibs());
        }
        if (!report.from().equals(report.to())) {
            title("Fixed in " + report.to() + " (" + found.fixed().size() + ")");
            printCves(found.fixed(), true);
        }
        title("In " + report.to() + " (" + found.left().size() + ")");
        printCves(found.left(), found.left().stream().anyMatch(c -> c.fixedIn() != null));
        if (!found.notFound().isEmpty()) {
            title("Others (" + found.notFound().size() + ")");
            found.notFound().forEach((id, why) -> printer().println("  " + id + ": " + why));
        }
        if (cveId != null && !found.cves().isEmpty()) {
            String first = found.firstWithout();
            printer().println();
            printer().println(first != null
                    ? "The first release that fixes all of those found: " + first
                    : "None of these releases fixes all of them");
        }
        if (found.onlyIds()) {
            printer().println();
            printer().println(UpgradeCves.ONLY_IDS);
        }
        printVersions(found.pinned(), found.managedBy());
    }

    private static ColumnData<UpgradeCves.Release> number(String header, Function<UpgradeCves.Release, Integer> value) {
        return new Column().header(header).headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                .with(r -> String.valueOf(value.apply(r)));
    }

    private void printCves(List<UpgradeCves.Cve> found, boolean fixedIn) {
        if (found.isEmpty()) {
            printer().println("  None");
            return;
        }
        int[] widths = {
                CamelTableColumns.measure("SEVERITY", Integer.MAX_VALUE, found, UpgradeCves.Cve::severity),
                CamelTableColumns.measure("CVE", Integer.MAX_VALUE, found, UpgradeCves.Cve::id),
                CamelTableColumns.measure("AFFECTS", MAX_AFFECTS, found, UpdateCheck::affects),
                fixedIn ? CamelTableColumns.measure("FIXED IN", Integer.MAX_VALUE, found, UpdateCheck::fixedIn) : 0 };
        List<ColumnData<UpgradeCves.Cve>> data = new ArrayList<>();
        data.add(new Column().header("SEVERITY").dataAlign(HorizontalAlign.LEFT).with(UpgradeCves.Cve::severity));
        data.add(new Column().header("CVE").dataAlign(HorizontalAlign.LEFT).with(UpgradeCves.Cve::id));
        data.add(new Column().header("AFFECTS").dataAlign(HorizontalAlign.LEFT)
                .maxWidth(MAX_AFFECTS, OverflowBehaviour.ELLIPSIS_LEFT).with(UpdateCheck::affects));
        if (fixedIn) {
            data.add(new Column().header("FIXED IN").dataAlign(HorizontalAlign.LEFT).with(UpdateCheck::fixedIn));
        }
        int width = CamelTableColumns.lastColumnWidth(terminalWidth(),
                TerminalWidthHelper.noBorderOverhead(data.size() + 1), widths);
        data.add(CamelTableColumns.lastText("SUMMARY", width).with(c -> c.summary() != null ? c.summary() : ""));
        printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, found, data));
    }

    private static String affects(UpgradeCves.Cve cve) {
        return cve.affects().get(0) + (cve.affects().size() > 1 ? " (+" + (cve.affects().size() - 1) + ")" : "");
    }

    private static String fixedIn(UpgradeCves.Cve cve) {
        return cve.fixedIn() != null ? cve.fixedIn() : "";
    }

    private void printLibraries(UpgradeLibraries compared, UpgradeReport report) {
        title("Libraries that Camel brings");
        if (compared.skipped() != null) {
            printer().println("  " + compared.skipped());
            return;
        }
        if (compared.runtime() != null) {
            printer().println("  With " + compared.runtime());
        }
        printer().println("  " + compared.libraries() + " in " + report.to() + ", " + compared.changed()
                          + " with another version than in " + report.from() + ", "
                          + (compared.steps().isEmpty() ? "none with a major step" : "with a major step:"));
        if (!compared.steps().isEmpty()) {
            printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, compared.steps(), Arrays.asList(
                    new Column().header("LIBRARY").dataAlign(HorizontalAlign.LEFT).with(UpgradeLibraries.Step::label),
                    new Column().header("FROM").dataAlign(HorizontalAlign.LEFT).with(UpgradeLibraries.Step::from),
                    new Column().header("TO").dataAlign(HorizontalAlign.LEFT).with(UpgradeLibraries.Step::to))));
        }
        UpgradeLibraries.Cves cves = compared.cves();
        title("Known vulnerabilities of these libraries");
        if (cves == null) {
            printer().println("  Not checked: " + compared.cveError());
        } else {
            printer().println("  " + cves.fixed().size() + " fixed by the update" + inBrackets(cves.fixed()) + ", "
                              + cves.left().size() + " in " + report.to() + (cves.left().isEmpty() ? "" : ":"));
            if (!cves.left().isEmpty()) {
                printLeft(cves.left());
            }
        }
        printVersions(compared.pinned(), compared.managedBy());
    }

    /** What the project can have another version of than the one Camel brings. */
    private void printVersions(Set<String> pinned, Set<String> managedBy) {
        if (!pinned.isEmpty()) {
            printer().println();
            printer().println("Left out, as the project gives them a version: " + String.join(", ", pinned));
        }
        if (!managedBy.isEmpty()) {
            printer().println();
            printer().println("The project can use other versions of the libraries, from " + String.join(", ", managedBy)
                              + ": camel dependency audit checks those it uses");
        }
    }

    private void printLeft(List<CveFinding> findings) {
        int severityW = CamelTableColumns.measure("SEVERITY", Integer.MAX_VALUE, findings, CveFinding::severity);
        int cveW = CamelTableColumns.measure("CVE", Integer.MAX_VALUE, findings, CveFinding::canonicalId);
        int libraryW = CamelTableColumns.measure("LIBRARY", Integer.MAX_VALUE, findings, CveFinding::firstGav);
        int width = CamelTableColumns.lastColumnWidth(terminalWidth(), TerminalWidthHelper.noBorderOverhead(4), severityW,
                cveW, libraryW);
        printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, findings, Arrays.asList(
                new Column().header("SEVERITY").dataAlign(HorizontalAlign.LEFT).with(CveFinding::severity),
                new Column().header("CVE").dataAlign(HorizontalAlign.LEFT).with(CveFinding::canonicalId),
                new Column().header("LIBRARY").dataAlign(HorizontalAlign.LEFT).with(CveFinding::firstGav),
                CamelTableColumns.lastText("SUMMARY", width).with(f -> f.summary() != null ? f.summary() : ""))));
    }

    private static String inBrackets(List<CveFinding> findings) {
        return findings.isEmpty() ? "" : " (" + UpgradeLibraries.counts(findings) + ")";
    }

    private void title(String title) {
        printer().println();
        printer().println(title);
    }

    private void printAdvisories(UpgradeReport report) {
        List<Advisory> advisories = report.advisories();
        if (advisories.isEmpty()) {
            return;
        }
        long fixed = advisories.stream().filter(Advisory::fixed).count();
        title("Security advisories of Camel " + report.from() + " (" + advisories.size() + ", " + fixed + " fixed in "
              + report.to() + ")");
        int severityW = CamelTableColumns.measure("SEVERITY", Integer.MAX_VALUE, advisories, a -> a.model().getSeverity());
        int cveW = CamelTableColumns.measure("CVE", Integer.MAX_VALUE, advisories, a -> a.model().getCve());
        int fixedW = CamelTableColumns.measure("FIXED IN", Integer.MAX_VALUE, advisories, UpdateCheck::fixedIn);
        int width = CamelTableColumns.lastColumnWidth(terminalWidth(), TerminalWidthHelper.noBorderOverhead(4), severityW,
                cveW, fixedW);
        printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, advisories, Arrays.asList(
                new Column().header("SEVERITY").dataAlign(HorizontalAlign.LEFT).with(a -> a.model().getSeverity()),
                new Column().header("CVE").dataAlign(HorizontalAlign.LEFT).with(a -> a.model().getCve()),
                new Column().header("FIXED IN").dataAlign(HorizontalAlign.LEFT).with(UpdateCheck::fixedIn),
                CamelTableColumns.lastText("SUMMARY", width).with(a -> a.model().getSummary()))));
    }

    private static String fixedIn(Advisory a) {
        return a.upgrade() != null ? a.upgrade() : "";
    }

    private void printNotes(List<Note> notes, String none) {
        if (notes.isEmpty()) {
            printer().println("  " + none);
        } else if (details) {
            for (Note note : notes) {
                UpgradeGuideEntryModel e = note.entry();
                printer().println();
                printer().println("## " + e.getTitle());
                printer().println();
                printer().println(e.getTo() + ", " + note.impact() + ": " + e.getUrl());
                if (e.getText() != null && !e.getText().isBlank()) {
                    printer().println();
                    printer().println(e.getText());
                }
            }
        } else {
            int impactW = CamelTableColumns.measure("IMPACT", Integer.MAX_VALUE, notes, Note::impact);
            int releaseW = CamelTableColumns.measure("RELEASE", Integer.MAX_VALUE, notes, n -> n.entry().getTo());
            int width = CamelTableColumns.lastColumnWidth(terminalWidth(), TerminalWidthHelper.noBorderOverhead(3),
                    impactW, releaseW);
            printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, notes, Arrays.asList(
                    new Column().header("IMPACT").dataAlign(HorizontalAlign.LEFT).with(Note::impact),
                    new Column().header("RELEASE").dataAlign(HorizontalAlign.LEFT).with(n -> n.entry().getTo()),
                    CamelTableColumns.lastText("NOTE", width).with(n -> n.entry().getTitle()))));
        }
    }

    /** How many notes there are of each impact, such as {@code (3 breaking, 1 info)}. */
    private static String counts(List<Note> notes) {
        List<String> parts = new ArrayList<>();
        for (String impact : UpgradeReport.IMPACTS) {
            long n = notes.stream().filter(note -> impact.equals(note.impact())).count();
            if (n > 0) {
                parts.add(n + " " + impact);
            }
        }
        return parts.isEmpty() ? "" : " (" + String.join(", ", parts) + ")";
    }
}
