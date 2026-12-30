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

import com.github.freva.asciitable.AsciiTable;
import com.github.freva.asciitable.Column;
import com.github.freva.asciitable.HorizontalAlign;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.commands.MavenResolverMixin;
import org.apache.camel.dsl.jbang.core.commands.update.ProjectUpgradeCheck.InUse;
import org.apache.camel.dsl.jbang.core.common.CamelTableColumns;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.dsl.jbang.core.common.TerminalWidthHelper;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Advisory;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Note;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.dsl.jbang.run.common.CatalogLoader;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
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
                           "  camel update check --fail-on=security",
                           "  camel update check --json --details" })
public class UpdateCheck extends CamelCommand {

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
        boolean failed = failed(report);
        if (json) {
            JsonObject doc = report.toJson(details);
            doc.put("versionFrom", inUse.where());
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
            return new InUse(checked("--from", from), "--from");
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
