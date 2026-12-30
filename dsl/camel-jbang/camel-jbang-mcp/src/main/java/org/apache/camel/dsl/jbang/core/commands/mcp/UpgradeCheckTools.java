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
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.Roots;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.update.ProjectUpgradeCheck;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Note;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeTargets;
import org.apache.camel.tooling.maven.MavenGav;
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
            @ToolArg(description = "Target Camel version, e.g. 4.22.3, or 4.22 for its newest release (default: the "
                                   + "newest release this server knows)",
                     required = false) String targetVersion,
            @ToolArg(description = "Current Camel version (default: read from the project)",
                     required = false) String currentVersion,
            @ToolArg(description = "The text of the notes with this in the component, title, text, release or impact, "
                                   + "e.g. camel-kafka, or a header, option or method the project uses",
                     required = false) String filter) {

        Path dir = directory(roots, directory);
        try {
            ProjectUpgradeCheck check = new ProjectUpgradeCheck(dir, cliVersion(), this::pom, this::loadCatalog);
            return check(check, targetVersion, currentVersion, filter);
        } catch (ToolCallException e) {
            throw e;
        } catch (Exception e) {
            throw new ToolCallException("Cannot check the project in " + dir + ": " + e.getMessage(), e);
        }
    }

    private JsonObject check(ProjectUpgradeCheck check, String targetVersion, String currentVersion, String filter)
            throws Exception {
        String from;
        String where;
        if (isSet(currentVersion)) {
            from = version("currentVersion", currentVersion);
            where = "currentVersion";
        } else {
            ProjectUpgradeCheck.InUse inUse = check.versionInUse().orElseThrow(() -> new ToolCallException(
                    (check.hasPom()
                            ? "The pom.xml, its parents and the BOMs it imports have no Camel version"
                            : "The directory has no pom.xml, and no camel.jbang.camel-version in application.properties")
                                                                                                           + ": give the version in use as currentVersion",
                    null));
            from = inUse.version();
            where = inUse.where();
        }
        String to;
        if (isSet(targetVersion)) {
            to = check.release(version("targetVersion", targetVersion));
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

        ProjectUpgradeCheck.Result result = check.report(from, to, LocalDate.now());
        UpgradeReport report = result.report();
        JsonObject answer = new JsonObject();
        answer.put("from", from);
        answer.put("versionFrom", where);
        answer.put("to", to);
        if (result.warning() != null) {
            answer.put("warning", result.warning());
        }
        if (isSet(filter)) {
            filtered(answer, report, filter.trim());
        } else {
            overview(answer, report, check);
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
            dir = roots != null && roots.isSupported() && roots.isServerInitiatedRequestSupported()
                    ? AuthoringTools.singleRoot(AuthoringTools.listRoots(roots)) : null;
            if (dir == null) {
                throw new ToolCallException("directory is required: the directory of the project (absolute path)", null);
            }
        }
        if (!Files.isDirectory(dir)) {
            throw new ToolCallException("Not a directory: " + dir, null);
        }
        return dir;
    }

    private static String version(String name, String value) {
        if (!ProjectUpgradeCheck.isVersion(value)) {
            throw new ToolCallException(name + " must be a Camel version, such as 4.22.3, was: " + value, null);
        }
        return value.trim();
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
