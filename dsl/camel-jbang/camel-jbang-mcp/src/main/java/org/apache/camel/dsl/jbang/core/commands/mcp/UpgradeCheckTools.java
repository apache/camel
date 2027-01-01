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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.Roots;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.cve.OsvClient;
import org.apache.camel.catalog.cve.VulnerabilitySource;
import org.apache.camel.dsl.jbang.core.commands.ai.ProjectArtifacts;
import org.apache.camel.dsl.jbang.core.commands.update.ProjectUpgradeCheck;
import org.apache.camel.dsl.jbang.core.common.OsvProxy;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeCves;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeData;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Note;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeTargets;
import org.apache.camel.tooling.maven.MavenDownloader;
import org.apache.camel.tooling.maven.MavenDownloaderImpl;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.model.ArtifactModel;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.apache.camel.tooling.model.UpgradeGuideEntryModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * MCP tool for the check of {@code camel update check}: what an upgrade of an existing project to a newer Camel version
 * brings. The first call answers with the titles of the notes, and a call with a filter with the text of some of them,
 * so the answers stay small.
 */
@McpSecured
@ApplicationScoped
public class UpgradeCheckTools {

    /**
     * For the description of a version. A model that reads "as x.y.z" there makes 4.18.0 of the 4.18 of the user, and
     * does not tell (local-model benchmark, Dec 2026). The error for 4.18 has the releases to choose from.
     */
    static final String AS_GIVEN = "exactly as the user gave it, also when it is only x.y: do not add a patch number";

    // the most notes that come with their text
    private static final int MAX_TEXTS = 10;

    @Inject
    CatalogService catalogService;

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    // the version of a project can be in a parent or BOM of a Maven repository
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = true),
          description = "What an upgrade of an existing Camel project to a newer version brings, as camel update check: "
                        + "the end of life of the version in use, the Java version the target needs, the security "
                        + "advisories the upgrade fixes, the components that are removed or deprecated, and the notes "
                        + "of the upgrade guides about what the project uses. Reads the pom.xml (with modules, parents "
                        + "and BOMs) or application.properties and the route files of the directory, and changes "
                        + "nothing. Without filter the notes have their title only; call it again with filter for the "
                        + "text of those that can apply. Use this to plan an upgrade, before camel_migration_recipes.")
    public JsonObject camel_migration_check(
            Roots roots,
            @ToolArg(description = "Project directory with the pom.xml (absolute path)", required = false) String directory,
            @ToolArg(description = "Target Camel version, " + AS_GIVEN
                                   + " (default: the newest release this server knows)",
                     required = false) String targetVersion,
            @ToolArg(description = "Current Camel version, " + AS_GIVEN + " (default: read from the project)",
                     required = false) String currentVersion,
            @ToolArg(description = "The text of the notes with this in the component, title, text, release or impact, "
                                   + "e.g. camel-kafka, or a header, option or method the project uses",
                     required = false) String filter,
            @ToolArg(description = "Also compare the third-party libraries that Camel brings: major version steps, and "
                                   + "known CVEs fixed by the upgrade or left. Slower: reads both versions from the "
                                   + "Maven repositories, and sends the library names and versions to OSV.dev. Not with "
                                   + "filter (default: false)",
                     required = false) Boolean libraries) {

        Path dir = directory(roots, directory);
        try {
            ProjectUpgradeCheck check = new ProjectUpgradeCheck(dir, cliVersion(), this::pom, this::loadCatalog);
            return check(check, targetVersion, currentVersion, filter, Boolean.TRUE.equals(libraries));
        } catch (ToolCallException e) {
            throw e;
        } catch (Exception e) {
            throw new ToolCallException("Cannot check the project in " + dir + ": " + e.getMessage(), e);
        }
    }

    private JsonObject check(
            ProjectUpgradeCheck check, String targetVersion, String currentVersion, String filter, boolean libraries)
            throws Exception {
        Step step = step(check, targetVersion, "currentVersion", currentVersion);
        String from = step.from();
        String to = step.to();

        ProjectUpgradeCheck.Result result = check.report(from, to, LocalDate.now());
        UpgradeReport report = result.report();
        JsonObject answer = new JsonObject();
        answer.put("from", from);
        answer.put("versionFrom", step.where());
        answer.put("to", to);
        if (result.warning() != null) {
            answer.put("warning", result.warning());
        }
        if (isSet(filter)) {
            filtered(answer, report, filter.trim());
        } else {
            overview(answer, report, check);
            if (libraries) {
                answer.put("libraries", check.libraries(report, sources()).toJson());
            }
        }
        if (from.equals(to)) {
            answer.put("nextStep", "The project is on Camel " + to + " already, so there are no notes. When its version"
                                   + " was changed as part of this upgrade, call this tool again with the version before"
                                   + " it as currentVersion: the version control of the project has it, such as git diff"
                                   + " of the pom.xml."
                                   + (isSet(targetVersion)
                                           ? ""
                                           : " No newer release is known: give targetVersion to check another one."));
        } else if (!report.notes().isEmpty()) {
            answer.put("tests", UpgradeReport.TESTS_HINT);
        }
        return answer;
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = true),
          description = "Which Camel release fixes a CVE. Use this for questions such as: which Camel version fixes "
                        + "CVE X, Y and Z, does an upgrade to a version fix them, and how many CVEs does each release "
                        + "have. Checks the CVEs of Camel itself and those of the third-party libraries that its "
                        + "components bring, such as Kafka, Netty or Jackson, in the version in use, the releases "
                        + "after it, and the target. The answer field has the result in words. Give directory for a "
                        + "project, or camelVersion and components without one: ask the user when you do not know "
                        + "them, and do not guess the version. Reads the Maven repositories, and sends the names "
                        + "and versions of the libraries to OSV.dev.")
    public JsonObject camel_cve_check(
            Roots roots,
            @ToolArg(description = "The CVE ids, separated by comma (default: all known CVEs)",
                     required = false) String cves,
            @ToolArg(description = "Project directory with the pom.xml (absolute path)", required = false) String directory,
            // no example version: a model copies one into the call
            @ToolArg(description = "The Camel version in use, " + AS_GIVEN + " (default: read from the project)",
                     required = false) String camelVersion,
            @ToolArg(description = "Without a project: the Camel components in use, separated by comma, e.g. kafka,http",
                     required = false) String components,
            @ToolArg(description = "The Camel version to upgrade to, " + AS_GIVEN
                                   + " (default: the newest release this server knows)",
                     required = false) String targetVersion) {

        List<String> ids = "all".equalsIgnoreCase(cves != null ? cves.trim() : null) ? List.of() : list(cves);
        List<String> notes = new ArrayList<>();
        try {
            ProjectUpgradeCheck check = project(roots, directory, camelVersion, components, ids);
            if (check != null) {
                if (isSet(components)) {
                    notes.add("The components are those of the project, not those given.");
                }
            } else if (isSet(camelVersion)) {
                Set<String> artifacts = new TreeSet<>();
                List<String> unknown = new ArrayList<>();
                check = new ProjectUpgradeCheck(List.of(), cliVersion(), this::loadCatalog);
                for (String name : list(components)) {
                    String artifact = artifact(name, check.data());
                    if (artifact != null) {
                        artifacts.add(artifact);
                        if (!name.startsWith("camel-")) {
                            // the catalog names the Jackson 3 line, and the project can be on the Jackson 2 line
                            artifacts.add(artifact.replace("jackson3", "jackson"));
                        }
                    } else {
                        unknown.add(name);
                    }
                }
                check = new ProjectUpgradeCheck(artifacts, cliVersion(), this::loadCatalog);
                if (!unknown.isEmpty()) {
                    notes.add("Not a Camel component, so not checked: " + String.join(", ", unknown) + ".");
                }
                if (artifacts.isEmpty()) {
                    notes.add("Only the core of Camel was checked. Call this tool again with components, or with"
                              + " directory, for the CVEs of the components in use and of their libraries.");
                }
            } else if (ids.isEmpty()) {
                throw new ToolCallException(
                        "camelVersion is required with components: ask the user for the Camel version in use, do not"
                                            + " guess it",
                        null);
            }
            if (check == null || !ids.isEmpty() && !isSet(camelVersion) && check.versionInUse().isEmpty()) {
                return withoutVersion(ids, check != null);
            }
            Step step = step(check, targetVersion, "camelVersion", camelVersion);
            ProjectUpgradeCheck.Result result = check.report(step.from(), step.to(), LocalDate.now());
            UpgradeCves found = check.cves(result, ids, sources());
            JsonObject answer = new JsonObject();
            if (!ids.isEmpty()) {
                // a model reads the answer, and often not what is beside it
                notes.add(0, found.answer());
                answer.put("answer", String.join(" ", notes));
            } else {
                if (found.notCheckedNote() != null) {
                    notes.add("fixedIn is the first of the releases checked. " + found.notCheckedNote()
                              + " Call this tool with cves for the exact release of some CVEs.");
                }
            }
            if (ids.isEmpty() && !notes.isEmpty()) {
                answer.put("note", String.join(" ", notes));
            }
            answer.put("from", step.from());
            answer.put("versionFrom", step.where());
            answer.put("to", step.to());
            answer.put("artifacts", new JsonArray(result.report().artifacts()));
            answer.putAll(found.toJson());
            return answer;
        } catch (ToolCallException e) {
            throw e;
        } catch (Exception e) {
            throw new ToolCallException("Cannot check the CVEs: " + e.getMessage(), e);
        }
    }

    /** The project in the directory, or in the one the client works in; null when the arguments are about none. */
    private ProjectUpgradeCheck project(
            Roots roots, String directory, String camelVersion, String components, List<String> ids)
            throws Exception {
        if (isSet(directory)) {
            return new ProjectUpgradeCheck(directory(roots, directory), cliVersion(), this::pom, this::loadCatalog);
        }
        if (isSet(camelVersion)) {
            return null;
        }
        boolean optional = isSet(components) || !ids.isEmpty();
        Path dir = optional ? rootOf(roots) : directory(roots, null);
        if (dir == null) {
            return null;
        }
        ProjectUpgradeCheck answer = new ProjectUpgradeCheck(dir, cliVersion(), this::pom, this::loadCatalog);
        return optional && answer.versionInUse().isEmpty() ? null : answer;
    }

    /**
     * The artifact of a component, data format or language, or null when Camel does not have it. The catalog does not
     * have those that were removed, but the upgrade guides and the advisories name them.
     */
    private String artifact(String name, UpgradeData data) {
        CamelCatalog catalog = catalogService.getDefaultCatalog();
        ArtifactModel<?> model = catalog.componentModel(name);
        if (model == null) {
            model = catalog.dataFormatModel(name);
        }
        if (model == null) {
            model = catalog.languageModel(name);
        }
        if (model != null) {
            return model.getArtifactId();
        }
        String artifact = ProjectArtifacts.artifactOf(name);
        if (!artifact.startsWith("camel-")) {
            artifact = "camel-" + artifact;
        }
        String id = artifact;
        boolean known = catalog.modelFromMavenGAV("org.apache.camel", id, null) != null
                || data.entries().stream().anyMatch(e -> e.getComponents().contains(id))
                || data.advisories().stream().anyMatch(a -> a.getComponents() != null && a.getComponents().contains(id));
        return known ? id : null;
    }

    /** What the security advisories of Camel say: the libraries need the version and the components in use. */
    private JsonObject withoutVersion(List<String> ids, boolean project) {
        List<SecurityAdvisoryModel> advisories
                = new ProjectUpgradeCheck(List.of(), cliVersion(), this::loadCatalog).data().advisories();
        List<String> parts = new ArrayList<>();
        boolean unknown = false;
        boolean ofCamel = false;
        for (String id : ids) {
            String known = UpgradeCves.ofCamel(id, advisories);
            unknown |= known == null;
            ofCamel |= known != null;
            parts.add(id + ": " + (known != null
                    ? known : "not a CVE of Camel itself, but can be one of a library that a component brings") + ".");
        }
        if (unknown) {
            parts.add("Which Camel release fixes a CVE of a library depends on the Camel version in use, "
                      + (project
                              ? "which the project does not have: ask the user for it, and call this tool again with"
                                + " camelVersion."
                              : "which was not given: call this tool again with directory when there is a project, or ask"
                                + " the user for the Camel version and the components in use.")
                      + " Do not guess the version.");
        }
        // what the advisories say looks like a complete answer
        if (ofCamel && unknown) {
            parts.add(0, "This is only a part of the answer.");
        } else if (ofCamel && !project) {
            parts.add("No project was checked: when there is one, call this tool again with directory to tell whether it is"
                      + " affected.");
        }
        JsonObject answer = new JsonObject();
        answer.put("answer", String.join(" ", parts));
        return answer;
    }

    private static List<String> list(String value) {
        return value == null ? List.of() : Stream.of(value.split("[,\\s]+")).filter(s -> !s.isEmpty()).toList();
    }

    private record Step(String from, String where, String to) {
    }

    /**
     * The version in use and the target.
     *
     * @param argument the name of the argument with the version in use
     */
    private Step step(ProjectUpgradeCheck check, String targetVersion, String argument, String currentVersion) {
        String from;
        String where;
        if (isSet(currentVersion)) {
            if (!ProjectUpgradeCheck.isVersion(currentVersion)) {
                throw new ToolCallException(
                        ProjectUpgradeCheck.notVersion(argument, currentVersion, check.data().releases())
                                            + ". Ask the user which one is in use, do not guess it",
                        null);
            }
            from = currentVersion.trim();
            where = argument;
        } else {
            ProjectUpgradeCheck.InUse inUse = check.versionInUse().orElseThrow(() -> new ToolCallException(
                    (check.hasPom()
                            ? "The pom.xml, its parents and the BOMs it imports have no Camel version"
                            : "The directory has no pom.xml, and no camel.jbang.camel-version in application.properties")
                                                                                                           + ": give the version in use as "
                                                                                                           + argument,
                    null));
            from = inUse.version();
            where = inUse.where();
        }
        String to;
        if (isSet(targetVersion)) {
            if (!ProjectUpgradeCheck.isVersion(targetVersion)) {
                throw new ToolCallException(
                        ProjectUpgradeCheck.notVersion("targetVersion", targetVersion, check.data().releases()), null);
            }
            to = targetVersion.trim();
        } else {
            to = UpgradeTargets.defaultOf(UpgradeTargets.of(from, check.data().releases(), cliVersion()), cliVersion());
            if (to == null) {
                // the newest one: the release in use and its advisories
                to = from;
            }
        }
        if (Versions.compare(from, to) > 0) {
            throw new ToolCallException(
                    "The project uses Camel " + from + " (" + where + "), which is newer than " + to
                                        + ": give a newer targetVersion",
                    null);
        }
        return new Step(from, where, to);
    }

    /** Where the libraries and their known vulnerabilities come from. */
    ProjectUpgradeCheck.Sources sources() {
        return new ProjectUpgradeCheck.Sources(downloader(), vulnerabilities());
    }

    private static void overview(JsonObject answer, UpgradeReport report, ProjectUpgradeCheck check) {
        JsonObject all = report.toJson(false);
        if (check.hasPom()) {
            answer.put("runtime", check.runtime());
        }
        for (String key : List.of("release", "java", "artifacts", "components", "advisories")) {
            if (all.get(key) != null) {
                answer.put(key, all.get(key));
            }
        }
        if (report.needsNewerJava()) {
            answer.put("needsNewerJava", true);
        }
        List<Note> own = report.notes().stream().filter(n -> !n.camel()).toList();
        List<Note> camel = report.notes().stream().filter(Note::camel).toList();
        List<Note> breaking = camel.stream().filter(n -> "breaking".equals(n.impact())).toList();
        answer.put("notes", titles(own));
        answer.put("camelBreakingNotes", titles(breaking));
        answer.put("otherCamelNotes", camel.size() - breaking.size());
        if (!report.missing().isEmpty()) {
            answer.put("notYetInTarget", titles(report.missing()));
        }
        answer.put("nextStep", "Read the text of the notes that can apply: call this tool again with filter, such as a"
                               + " component of artifacts. Check them against the routes and the configuration: a note"
                               + " can be about an option the project does not use. Then call camel_migration_recipes"
                               + " for the commands of the upgrade.");
    }

    private static void filtered(JsonObject answer, UpgradeReport report, String filter) {
        String term = filter.toLowerCase(Locale.ROOT);
        // those about the term first, then those that have it in their text, such as a header or an option
        List<Note> found = new ArrayList<>(report.notes().stream().filter(n -> matches(n, term)).toList());
        if (report.notes().stream().noneMatch(n -> isReleaseOrImpact(n, term))) {
            report.notes().stream().filter(n -> !matches(n, term) && textHas(n, term)).forEach(found::add);
        }
        answer.put("filter", filter);
        answer.put("found", found.size());
        JsonArray list = new JsonArray();
        for (Note note : found.subList(0, Math.min(MAX_TEXTS, found.size()))) {
            JsonObject o = title(note);
            o.put("text", note.entry().getText());
            o.put("url", note.entry().getUrl());
            list.add(o);
        }
        answer.put("notes", list);
        if (found.size() > MAX_TEXTS) {
            answer.put("moreNotes", titles(found.subList(MAX_TEXTS, found.size())));
            answer.put("nextStep", "moreNotes have their title only: use a word of the title as filter for their text.");
        } else if (found.isEmpty()) {
            answer.put("nextStep", "No note of this upgrade matches. The notes are those about what the project uses and"
                                   + " about Camel itself; camel_migration_guide_search searches all of them.");
        }
    }

    private static boolean matches(Note note, String term) {
        UpgradeGuideEntryModel e = note.entry();
        return e.getTitle().toLowerCase(Locale.ROOT).contains(term) || e.getComponents().contains(term)
                || isReleaseOrImpact(note, term);
    }

    private static boolean isReleaseOrImpact(Note note, String term) {
        return term.equals(note.entry().getTo()) || term.equals(note.impact());
    }

    /** Whether the components, the title and the text have all the words, such as "camel-minio - CopySource". */
    private static boolean textHas(Note note, String term) {
        UpgradeGuideEntryModel e = note.entry();
        String text = (String.join(" ", e.getComponents()) + "\n" + e.getTitle() + "\n" + e.getText())
                .toLowerCase(Locale.ROOT);
        // a dash between the words is not a word
        List<String> words = Stream.of(term.split("\\s+")).filter(w -> w.chars().anyMatch(Character::isLetterOrDigit))
                .toList();
        return !words.isEmpty() && words.stream().allMatch(text::contains);
    }

    private static JsonArray titles(List<Note> notes) {
        JsonArray list = new JsonArray();
        notes.forEach(n -> list.add(title(n)));
        return list;
    }

    private static JsonObject title(Note note) {
        JsonObject o = new JsonObject();
        o.put("impact", note.impact());
        o.put("release", note.entry().getTo());
        o.put("title", note.entry().getTitle());
        return o;
    }

    private static Path directory(Roots roots, String directory) {
        Path dir;
        if (isSet(directory)) {
            dir = Path.of(directory.trim());
            if (!dir.isAbsolute()) {
                throw new ToolCallException("directory must be an absolute path, was: " + directory, null);
            }
        } else {
            dir = rootOf(roots);
            if (dir == null) {
                throw new ToolCallException("directory is required: the directory of the project (absolute path)", null);
            }
        }
        if (!Files.isDirectory(dir)) {
            throw new ToolCallException("Not a directory: " + dir, null);
        }
        return dir;
    }

    /** The directory that the client works in, or null when it does not tell. */
    private static Path rootOf(Roots roots) {
        return roots != null && roots.isSupported() && roots.isServerInitiatedRequestSupported()
                ? AuthoringTools.singleRoot(AuthoringTools.listRoots(roots)) : null;
    }

    private static boolean isSet(String value) {
        return value != null && !value.isBlank();
    }

    /** The Camel version of the server, which its catalog is of. */
    String cliVersion() {
        return catalogService.getDefaultCatalog().getCatalogVersion();
    }

    /** A pom in the Maven repositories, or null when they do not have it. */
    Path pom(MavenGav gav) {
        return ProjectUpgradeCheck.poms(catalogService::downloader).apply(gav);
    }

    /** The Maven repositories that the libraries are read from. */
    MavenDownloader downloader() {
        return catalogService.downloader();
    }

    /** Where the known vulnerabilities of the libraries come from. */
    VulnerabilitySource vulnerabilities() {
        return new OsvClient(
                OsvProxy.resolve(downloader() instanceof MavenDownloaderImpl impl ? impl : null, System.getenv()));
    }

    /** The catalog of a version that is newer than this server. */
    CamelCatalog loadCatalog(String version) {
        try {
            return catalogService.loadCatalog("main", version, null);
        } catch (Exception e) {
            // not the message of the exception, which lists the repository URLs: they can have credentials
            throw new ToolCallException(
                    "Cannot load the catalog of Camel " + version + ": is it a release? camel_version_list has them", e);
        }
    }
}
