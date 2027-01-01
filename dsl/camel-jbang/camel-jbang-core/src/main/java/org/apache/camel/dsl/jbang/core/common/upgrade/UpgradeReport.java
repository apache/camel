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
package org.apache.camel.dsl.jbang.core.common.upgrade;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.UpgradeGuideHelper;
import org.apache.camel.catalog.cve.SecurityAdvisoryHelper;
import org.apache.camel.dsl.jbang.core.common.outdated.CamelRelease;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.tooling.model.ArtifactModel;
import org.apache.camel.tooling.model.ReleaseModel;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.apache.camel.tooling.model.UpgradeGuideEntryModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * What an upgrade of an integration to a newer Camel version brings, from the data of the catalog: where the version in
 * use stands, the security advisories the upgrade fixes, the Java version it needs, the components in use that are
 * deprecated or removed, and the entries of the upgrade guides that are about what the integration uses. It only reads,
 * so the command, a view and an AI prompt can share it.
 *
 * @param from       the Camel version in use
 * @param to         the Camel version to upgrade to
 * @param release    where the version in use stands among the releases
 * @param javaFrom   the lowest Java version of the version in use, 0 when not known
 * @param javaTo     the lowest Java version of the target, 0 when not known
 * @param artifacts  the Camel artifacts the integration uses
 * @param components the artifacts in use that are deprecated or removed in the target
 * @param advisories the security advisories that affect the version in use, for what the integration uses
 * @param notes      the entries of the upgrade guides that apply, the most important ones first
 * @param missing    the changes that the version in use has as a backport, and the target does not have yet
 * @param total      how many entries of the upgrade guides the upgrade has, also for what the integration does not use
 */
public record UpgradeReport(
        String from, String to, CamelRelease release, int javaFrom, int javaTo, Set<String> artifacts,
        List<Component> components, List<Advisory> advisories, List<Note> notes, List<Note> missing, int total) {

    /** The impacts of a note, the most important one first. */
    public static final List<String> IMPACTS = List.of("breaking", "behavior", "deprecation", "info");

    // the titles about a whole artifact, rather than about an option of it
    private static final Pattern REMOVED = Pattern.compile("camel-.* - removed(?:,.*)?");
    private static final Pattern DEPRECATED = Pattern.compile("camel-.* - deprecated(?:,.*)?");

    // the subprojects with releases of their own
    private static final Pattern SUBPROJECT = Pattern.compile("(?i)\\b(?:karavan|kameleon|camel[ -]k)\\b");

    /** What to know when the notes are checked against a project, mostly for an AI agent. */
    public static final String TESTS_HINT = "Passing tests do not show that a note does not apply: many changes are in"
                                            + " behavior that the tests of a project do not cover. Check each note"
                                            + " against the routes, the code and the configuration.";

    // the modules that are in every Camel application, beside the camel-core ones
    private static final Set<String> CAMEL_ITSELF = Set.of(
            "camel-api", "camel-base", "camel-base-engine", "camel-main", "camel-management", "camel-management-api",
            "camel-support", "camel-util", "camel-util-json");

    /**
     * An artifact in use that is deprecated or removed in the target.
     *
     * @param artifact the artifact id
     * @param removed  whether it is removed, or else deprecated
     * @param since    the release that deprecated or removed it, null when not known
     */
    public record Component(String artifact, boolean removed, String since) {
    }

    /**
     * A security advisory that affects the version in use.
     *
     * @param model   the advisory
     * @param fixed   whether the target is not affected
     * @param upgrade the release that fixes it for the version in use, null when not known
     */
    public record Advisory(SecurityAdvisoryModel model, boolean fixed, String upgrade) {
    }

    /**
     * An entry of the upgrade guides.
     *
     * @param entry the entry
     * @param camel whether it is about Camel itself (such as camel-core) or nothing in particular, rather than about an
     *              artifact the integration names
     */
    public record Note(UpgradeGuideEntryModel entry, boolean camel) {

        /** The impact, info when the entry has none. */
        public String impact() {
            return entry.getImpact() != null ? entry.getImpact() : "info";
        }
    }

    /**
     * The report of an upgrade.
     *
     * @param from      the Camel version in use
     * @param to        the Camel version to upgrade to, newer than the one in use
     * @param artifacts the Camel artifacts the integration uses, such as camel-kafka
     * @param catalog   the catalog the components are looked up in
     * @param data      the releases, the advisories and the upgrade guides
     * @param today     the date to compare the end of life with
     */
    public static UpgradeReport of(
            String from, String to, Set<String> artifacts, CamelCatalog catalog, UpgradeData data, LocalDate today) {
        List<UpgradeGuideEntryModel> entries = UpgradeGuideHelper.entries(data.entries(), from, to);
        return new UpgradeReport(
                from, to, CamelRelease.of(from, data.releases(), today),
                java(from, data.releases()), java(to, data.releases()), artifacts,
                components(to, artifacts, catalog, data.entries(), entries), advisories(from, to, artifacts, data.advisories()),
                notes(entries, artifacts), notes(missing(data.entries(), from, to), artifacts),
                entries.size());
    }

    /** Whether the artifact is a module of Camel itself, which every application has without declaring it. */
    public static boolean isCamelItself(String artifact) {
        return artifact.startsWith("camel-core") || CAMEL_ITSELF.contains(artifact);
    }

    /**
     * The backports that the target does not have yet. An entry of a patch release that is not linked to the one of a
     * later minor release does not tell where else the change is, so it is left out.
     */
    private static List<UpgradeGuideEntryModel> missing(List<UpgradeGuideEntryModel> all, String from, String to) {
        return UpgradeGuideHelper.missing(all, from, to).stream()
                .filter(e -> !e.getId().equals(e.getChange())).toList();
    }

    private static List<Note> notes(List<UpgradeGuideEntryModel> entries, Set<String> artifacts) {
        List<Note> answer = new ArrayList<>();
        for (UpgradeGuideEntryModel entry : entries) {
            List<String> components = entry.getComponents();
            if (components.stream().anyMatch(c -> !isCamelItself(c) && artifacts.contains(c))) {
                answer.add(new Note(entry, false));
            } else if (components.isEmpty() || components.stream().anyMatch(UpgradeReport::isCamelItself)) {
                answer.add(new Note(entry, true));
            }
        }
        // a stable sort: the notes of the same impact stay in the order of the guides
        answer.sort(Comparator.comparing(Note::camel).thenComparingInt(n -> IMPACTS.indexOf(n.impact())));
        return answer;
    }

    private static List<Advisory> advisories(
            String from, String to, Set<String> artifacts, List<SecurityAdvisoryModel> all) {
        List<Advisory> answer = new ArrayList<>();
        for (SecurityAdvisoryModel a : affecting(from, artifacts, all)) {
            boolean affected = Boolean.TRUE.equals(SecurityAdvisoryHelper.affectsVersion(a.getAffected(), to));
            answer.add(new Advisory(a, !affected, SecurityAdvisoryHelper.upgradeTo(a.getAffected(), a.getFixed(), from)));
        }
        List<String> severities = List.of("CRITICAL", "HIGH", "MEDIUM", "LOW");
        answer.sort(Comparator.comparingInt((Advisory a) -> {
            int index = a.model().getSeverity() != null
                    ? severities.indexOf(a.model().getSeverity().toUpperCase()) : -1;
            return index < 0 ? severities.size() : index;
        }).thenComparing(a -> a.model().getCve(), Comparator.reverseOrder()));
        return answer;
    }

    /** The advisories that affect a version, for what the integration uses. */
    static List<SecurityAdvisoryModel> affecting(
            String version, Set<String> artifacts, List<SecurityAdvisoryModel> all) {
        List<SecurityAdvisoryModel> answer = new ArrayList<>();
        for (SecurityAdvisoryModel a : all) {
            if (!Boolean.TRUE.equals(SecurityAdvisoryHelper.affectsVersion(a.getAffected(), version))) {
                continue;
            }
            List<String> components = a.getComponents();
            // an advisory that names no component may be about any, unless it is about a subproject
            if (components == null || components.isEmpty()
                    ? a.getSummary() == null || !SUBPROJECT.matcher(a.getSummary()).find()
                    : components.stream().anyMatch(c -> isCamelItself(c) || artifacts.contains(c))) {
                answer.add(a);
            }
        }
        return answer;
    }

    private static List<Component> components(
            String to, Set<String> artifacts, CamelCatalog catalog, List<UpgradeGuideEntryModel> all,
            List<UpgradeGuideEntryModel> entries) {
        Map<String, String> removed = releases(REMOVED, artifacts, entries);
        Map<String, String> deprecated = releases(DEPRECATED, artifacts, all);
        for (ArtifactModel<?> model : models(catalog)) {
            if (model.isDeprecated() && artifacts.contains(model.getArtifactId())) {
                // null when no guide has the release
                deprecated.putIfAbsent(model.getArtifactId(), model.getDeprecatedSince());
            }
        }
        List<Component> answer = new ArrayList<>();
        removed.forEach((artifact, since) -> answer.add(new Component(artifact, true, since)));
        deprecated.forEach((artifact, since) -> {
            if (!removed.containsKey(artifact) && (since == null || Versions.compare(since, to) <= 0)) {
                answer.add(new Component(artifact, false, since));
            }
        });
        return answer;
    }

    /** The first release that has an entry with such a title, by artifact. */
    private static Map<String, String> releases(
            Pattern title, Set<String> artifacts, List<UpgradeGuideEntryModel> entries) {
        Map<String, String> answer = new TreeMap<>();
        for (UpgradeGuideEntryModel entry : entries) {
            if (title.matcher(entry.getTitle()).matches()) {
                entry.getComponents().stream().filter(artifacts::contains).forEach(
                        a -> answer.merge(a, entry.getTo(), (x, y) -> Versions.compare(x, y) <= 0 ? x : y));
            }
        }
        return answer;
    }

    private static Collection<ArtifactModel<?>> models(CamelCatalog catalog) {
        List<ArtifactModel<?>> answer = new ArrayList<>();
        catalog.findComponentNames().forEach(n -> answer.add(catalog.componentModel(n)));
        catalog.findDataFormatNames().forEach(n -> answer.add(catalog.dataFormatModel(n)));
        catalog.findLanguageNames().forEach(n -> answer.add(catalog.languageModel(n)));
        catalog.findOtherNames().forEach(n -> answer.add(catalog.otherModel(n)));
        answer.removeIf(m -> m == null || m.getArtifactId() == null);
        return answer;
    }

    /**
     * The lowest Java version of a Camel version, from its release, or from the newest known release before it, as the
     * catalog of a release does not have the release itself; 0 when not known.
     */
    private static int java(String version, List<ReleaseModel> releases) {
        ReleaseModel best = null;
        for (ReleaseModel r : releases) {
            if (r.getJdk() != null && Versions.isStable(r.getVersion()) && Versions.compare(r.getVersion(), version) <= 0
                    && (best == null || Versions.compare(r.getVersion(), best.getVersion()) > 0)) {
                best = r;
            }
        }
        if (best == null) {
            return 0;
        }
        int lowest = 0;
        for (String jdk : best.getJdk().split(",")) {
            try {
                int v = Integer.parseInt(jdk.trim());
                lowest = lowest == 0 ? v : Math.min(lowest, v);
            } catch (NumberFormatException e) {
                // not a version number
            }
        }
        return lowest;
    }

    /** Whether the target needs a newer Java version than the version in use. */
    public boolean needsNewerJava() {
        return javaFrom > 0 && javaTo > javaFrom;
    }

    /**
     * The report as JSON.
     *
     * @param text whether the notes have their whole text, as Markdown
     */
    public JsonObject toJson(boolean text) {
        JsonObject doc = new JsonObject();
        doc.put("from", from);
        doc.put("to", to);
        if (release != null) {
            doc.put("release", release.toJson());
        }
        if (javaFrom > 0 && javaTo > 0) {
            JsonObject java = new JsonObject();
            java.put("from", javaFrom);
            java.put("to", javaTo);
            doc.put("java", java);
        }
        doc.put("artifacts", new JsonArray(artifacts));
        JsonArray list = new JsonArray();
        for (Component c : components) {
            JsonObject o = new JsonObject();
            o.put("artifact", c.artifact());
            o.put("state", c.removed() ? "removed" : "deprecated");
            putIfSet(o, "since", c.since());
            list.add(o);
        }
        doc.put("components", list);
        list = new JsonArray();
        for (Advisory a : advisories) {
            JsonObject o = new JsonObject();
            o.put("cve", a.model().getCve());
            putIfSet(o, "severity", a.model().getSeverity());
            putIfSet(o, "summary", a.model().getSummary());
            putIfSet(o, "components", a.model().getComponents());
            o.put("fixed", a.fixed());
            putIfSet(o, "fixedIn", a.upgrade());
            putIfSet(o, "url", a.model().getUrl());
            list.add(o);
        }
        doc.put("advisories", list);
        doc.put("notes", toJson(notes, text));
        doc.put("missing", toJson(missing, text));
        doc.put("totalNotes", total);
        return doc;
    }

    private static JsonArray toJson(List<Note> notes, boolean text) {
        JsonArray list = new JsonArray();
        for (Note n : notes) {
            UpgradeGuideEntryModel e = n.entry();
            JsonObject o = new JsonObject();
            o.put("id", e.getId());
            o.put("release", e.getTo());
            o.put("title", e.getTitle());
            o.put("components", e.getComponents());
            o.put("kind", e.getKind());
            o.put("impact", n.impact());
            o.put("scope", n.camel() ? "camel" : "component");
            putIfSet(o, "summary", e.getSummary());
            if (text) {
                putIfSet(o, "text", e.getText());
            }
            o.put("url", e.getUrl());
            list.add(o);
        }
        return list;
    }

    private static void putIfSet(JsonObject o, String key, Object value) {
        if (value != null) {
            o.put(key, value);
        }
    }
}
