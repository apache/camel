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

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.cve.CveFinding;
import org.apache.camel.catalog.cve.CveScan;
import org.apache.camel.catalog.cve.Dependency;
import org.apache.camel.catalog.cve.OsvClient;
import org.apache.camel.catalog.cve.VulnerabilitySource;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.model.ReleaseModel;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * The known vulnerabilities (CVEs) before and after an upgrade: those of Camel itself and its components, and those of
 * the third-party libraries they bring, in the version in use, the releases on the way and the target.
 *
 * @param releases    the releases, from the version in use to the target
 * @param cves        the vulnerabilities, those left in the target first, and the worst first
 * @param notFound    the ids asked for that none of the releases has, with what is known about them
 * @param withoutLibs why the libraries are not part of it, null when they are
 * @param pinned      the libraries that the project gives a version itself, which are left out
 * @param managedBy   the BOMs and parents of the project that can give the libraries another version
 * @param runtime     the runtime that gives libraries a version, such as Spring Boot, or null when only Camel does
 * @param onlyIds     whether only the vulnerabilities asked for are part of it, so the releases can have others
 * @param notChecked  the releases from the version in use to the target that were not checked, so what is told about
 *                    the first release with a fix, and the later ones, can be different for them
 * @param recommended the release to upgrade to that has none of the vulnerabilities: the newest one of its line, or
 *                    null
 * @param newer       the newest known release of the line of the target when it is newer than the target, or null
 * @param later       whether there are releases after the target
 */
public record UpgradeCves(
        List<Release> releases, List<Cve> cves, Map<String, String> notFound, String withoutLibs, Set<String> pinned,
        Set<String> managedBy, String runtime, boolean onlyIds, List<String> notChecked, String recommended, String newer,
        boolean later) {

    /** Goes with an answer about some vulnerabilities only, as the numbers of a release then look like all it has. */
    public static final String ONLY_IDS = "Only these CVEs were checked: the releases can have others.";

    // each one is read from the Maven repositories
    private static final int MAX_BETWEEN = 12;

    /**
     * How many vulnerabilities a release has.
     *
     * @param version    the release
     * @param runtime    the version of the runtime that goes with it, such as the one of Spring Boot, or null
     * @param camel      those of Camel itself and its components
     * @param libraries  those of the third-party libraries
     * @param bySeverity how many of each severity ({@link CveScan#SEVERITY_ORDER}), of both
     * @param fixed      how many of each severity the version in use has and this release does not
     */
    public record Release(
            String version, String runtime, int camel, int libraries, Map<String, Integer> bySeverity,
            Map<String, Integer> fixed) {

        public int total() {
            return camel + libraries;
        }

        /** How many the version in use has and this release does not. */
        public int totalFixed() {
            return fixed.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    /**
     * A vulnerability.
     *
     * @param id          the CVE, or the id of the record when it has none
     * @param severity    CRITICAL, HIGH, MEDIUM, LOW or UNKNOWN
     * @param camel       whether it is of Camel, rather than of a third-party library
     * @param affects     the Camel components or the libraries
     * @param summary     what it is about, may be null
     * @param inUse       whether the version in use has it
     * @param left        whether the target has it
     * @param fixedIn     the first of the releases after one that has it that does not, null when there is none
     * @param stillIn     the later releases than that one that have it: a patch release can be newer than the next
     *                    minor
     * @param recommended the release to upgrade to for the fix: the newest one of its line, or null
     */
    public record Cve(
            String id, String severity, boolean camel, List<String> affects, String summary, boolean inUse,
            boolean left, String fixedIn, List<String> stillIn, String recommended) {
    }

    /**
     * The releases to compare: the version in use, the newer releases of its line, the newest release of each later LTS
     * line, and the target.
     */
    public static List<String> releases(String from, String to, List<ReleaseModel> known) {
        Map<String, String> lts = new LinkedHashMap<>();
        Set<String> answer = new TreeSet<>(Versions::compare);
        for (ReleaseModel r : known) {
            String v = r.getVersion();
            if (!Versions.isStable(v) || Versions.compare(v, from) <= 0 || Versions.compare(v, to) >= 0) {
                continue;
            }
            String line = Versions.lineOf(v);
            if (line.equals(Versions.lineOf(from))) {
                answer.add(v);
            } else if ("lts".equals(r.getKind()) && !line.equals(Versions.lineOf(to))) {
                lts.merge(line, v, (a, b) -> Versions.compare(a, b) >= 0 ? a : b);
            }
        }
        answer.addAll(lts.values());
        answer.add(from);
        answer.add(to);
        return List.copyOf(answer);
    }

    /**
     * Compares the vulnerabilities of the releases.
     *
     * @param from            the version in use
     * @param to              the target
     * @param known           the known releases
     * @param ids             only these vulnerabilities, or empty for all
     * @param artifacts       the Camel artifacts the project uses, such as camel-kafka
     * @param advisories      the security advisories of Camel
     * @param pinned          the {@code groupId:artifactId} that the project gives a version itself
     * @param managedBy       the BOMs and parents of the project that can give the libraries another version
     * @param resolver        reads the libraries from the Maven repositories
     * @param catalog         the catalog
     * @param vulnerabilities where the known vulnerabilities of the libraries come from
     */
    public static UpgradeCves of(
            String from, String to, List<ReleaseModel> known, Collection<String> ids, Set<String> artifacts,
            List<SecurityAdvisoryModel> advisories, Set<String> pinned, Set<String> managedBy,
            UpgradeLibraries.Resolver resolver,
            CamelCatalog catalog, VulnerabilitySource vulnerabilities) {
        Set<String> leftOut = new TreeSet<>();
        String without = null;
        List<String> versions;
        try {
            versions = resolver.releases(from, to, known);
        } catch (Exception e) {
            without = UpgradeLibraries.describe(e, to);
            versions = releases(from, to, known);
        }
        List<String> newest = newestOfLines(versions);
        Map<String, Libraries> libraries = new LinkedHashMap<>();
        for (int i = 0; i < versions.size() && without == null; i++) {
            String version = versions.get(i);
            try {
                libraries.put(version, new Libraries(
                        resolver.runtimeVersion(version),
                        UpgradeLibraries.libraries(version, artifacts, pinned, leftOut, resolver).values()));
            } catch (Exception e) {
                without = UpgradeLibraries.describe(e, version);
            }
        }
        if (without == null) {
            without = audit(libraries, catalog, vulnerabilities);
        }
        if (without != null) {
            // numbers of some releases only cannot be compared
            libraries.clear();
        }

        Map<String, Found> found = found(versions, artifacts, advisories, libraries);
        Map<String, String> notFound = new LinkedHashMap<>();
        if (!ids.isEmpty()) {
            for (String id : ids) {
                if (found.values().stream().noneMatch(f -> f.is(id))) {
                    String advisory = ofCamel(id, advisories);
                    notFound.put(id.toUpperCase(Locale.ROOT), notFound(advisory, !libraries.isEmpty(), artifacts.isEmpty()));
                }
            }
            keep(found, ids);
            // one between those compared can have the fix already, or a later one the vulnerability again
            List<String> between = found.isEmpty() ? List.of() : between(from, to, versions, known);
            if (without == null) {
                boolean ofLibraries = found.values().stream().anyMatch(f -> !f.camel);
                between = readBetween(ofLibraries ? toCheck(between, found, versions) : between, ofLibraries, artifacts,
                        pinned, leftOut, resolver, catalog, vulnerabilities, libraries);
            }
            if (!between.isEmpty()) {
                Set<String> more = new TreeSet<>(Versions::compare);
                more.addAll(versions);
                more.addAll(between);
                versions = List.copyOf(more);
                found = found(versions, artifacts, advisories, libraries);
                keep(found, ids);
                found.values().removeIf(f -> notFound.keySet().stream().anyMatch(f::is));
            }
        }

        List<String> all = versions;
        List<Cve> cves = new ArrayList<>(found.values().stream().map(f -> f.cve(all, newest)).toList());
        cves.sort(Comparator.comparing(Cve::left).reversed().thenComparingInt(c -> CveScan.severityIndex(c.severity()))
                .thenComparing(Cve::id));
        List<Release> releases = new ArrayList<>();
        for (int i = 0; i < versions.size(); i++) {
            int index = i;
            List<Found> has = found.values().stream().filter(f -> f.in.contains(index)).toList();
            List<Found> gone = found.values().stream().filter(f -> f.in.contains(0) && !f.in.contains(index)).toList();
            int camel = (int) has.stream().filter(f -> f.camel).count();
            releases.add(new Release(
                    versions.get(i), without == null ? libraries.get(versions.get(i)).runtime : null, camel,
                    has.size() - camel, bySeverity(has), bySeverity(gone)));
        }
        return new UpgradeCves(
                releases, cves, notFound, without, leftOut, managedBy, resolver.runtimeName(), !ids.isEmpty(),
                found.isEmpty() ? List.of() : between(from, to, versions, known),
                releases.stream().skip(1).filter(v -> v.total() == 0 && newest.contains(v.version())).map(Release::version)
                        .findFirst().orElse(null),
                known.stream().map(ReleaseModel::getVersion)
                        .filter(v -> Versions.isStable(v) && Versions.lineOf(v).equals(Versions.lineOf(to))
                                && Versions.compare(v, to) > 0)
                        .max(Versions::compare).orElse(null),
                known.stream().map(ReleaseModel::getVersion)
                        .anyMatch(v -> Versions.isStable(v) && Versions.compare(v, to) > 0));
    }

    /** The newest release of each line, of those that are compared: what to upgrade to, rather than the first fix. */
    private static List<String> newestOfLines(List<String> versions) {
        Map<String, String> answer = new LinkedHashMap<>();
        versions.forEach(v -> answer.put(Versions.lineOf(v), v));
        return List.copyOf(answer.values());
    }

    /** The libraries that a release brings, with the version of the runtime, and their vulnerabilities. */
    private static final class Libraries {
        private final String runtime;
        private final Collection<MavenGav> gavs;
        private List<CveFinding> findings = List.of();

        private Libraries(String runtime, Collection<MavenGav> gavs) {
            this.runtime = runtime;
            this.gavs = gavs;
        }
    }

    /** Looks up the vulnerabilities of the libraries. Returns the error, or null. */
    private static String audit(
            Map<String, Libraries> libraries, CamelCatalog catalog, VulnerabilitySource vulnerabilities) {
        VulnerabilitySource all = lookup(libraries.values().stream().map(l -> l.gavs).toList(), vulnerabilities);
        if (all.lastError() == null) {
            libraries.values().forEach(l -> l.findings = UpgradeLibraries.audit(l.gavs, catalog, all).findings());
        }
        return all.lastError();
    }

    /** The vulnerabilities by id, with the index of the releases that have them. */
    private static Map<String, Found> found(
            List<String> versions, Set<String> artifacts, List<SecurityAdvisoryModel> advisories,
            Map<String, Libraries> libraries) {
        Map<String, Found> found = new LinkedHashMap<>();
        for (int i = 0; i < versions.size(); i++) {
            for (SecurityAdvisoryModel a : UpgradeReport.affecting(versions.get(i), artifacts, advisories)) {
                found.computeIfAbsent(a.getCve(), k -> new Found(
                        k, CveScan.normalizeSeverity(a.getSeverity()), true, affects(a), a.getSummary(), List.of())).in.add(i);
            }
            if (!libraries.isEmpty()) {
                for (CveFinding f : libraries.get(versions.get(i)).findings) {
                    found.computeIfAbsent(f.canonicalId(), k -> new Found(
                            k, f.severity(), false, f.affectedGavs().stream().map(CveScan::ga).distinct().toList(),
                            f.summary(), f.aliases())).in.add(i);
                }
            }
        }
        return found;
    }

    private static void keep(Map<String, Found> found, Collection<String> ids) {
        found.values().removeIf(f -> ids.stream().noneMatch(f::is));
    }

    /** The known releases from the version in use to the target that are not part of the comparison. */
    private static List<String> between(String from, String to, List<String> versions, List<ReleaseModel> known) {
        return known.stream().map(ReleaseModel::getVersion)
                .filter(v -> Versions.isStable(v) && !versions.contains(v) && Versions.compare(v, from) > 0
                        && Versions.compare(v, to) < 0)
                .distinct().sorted(Versions::compare).toList();
    }

    /**
     * Those to read. When they are many, first those of the line that has the fix, which can have it earlier, and then
     * the newest ones.
     */
    private static List<String> toCheck(List<String> between, Map<String, Found> found, List<String> versions) {
        Set<String> lines = new HashSet<>();
        for (Found f : found.values()) {
            int fixed = f.fixed(versions.size());
            if (fixed > 0) {
                lines.add(Versions.lineOf(versions.get(fixed)));
            }
        }
        Comparator<String> oldest = Versions::compare;
        Comparator<String> first = Comparator.comparing(v -> !lines.contains(Versions.lineOf(v)));
        return between.stream().sorted(first.thenComparing(oldest.reversed()))
                .limit(MAX_BETWEEN).sorted(oldest).toList();
    }

    /** Reads the libraries of the releases, and returns those releases that could be checked. */
    private static List<String> readBetween(
            List<String> between, boolean ofLibraries, Set<String> artifacts, Set<String> pinned, Set<String> leftOut,
            UpgradeLibraries.Resolver resolver, CamelCatalog catalog, VulnerabilitySource vulnerabilities,
            Map<String, Libraries> libraries) {
        Map<String, Libraries> more = new LinkedHashMap<>();
        for (String version : between) {
            try {
                // the advisories tell about those of Camel, so nothing is read
                more.put(version, ofLibraries
                        ? new Libraries(
                                resolver.runtimeVersion(version),
                                UpgradeLibraries.libraries(version, artifacts, pinned, leftOut, resolver).values())
                        : new Libraries(null, List.of()));
            } catch (Exception e) {
                // not checked, which the answer tells: Quarkus does not have a platform for every release
            }
        }
        if (ofLibraries && !more.isEmpty() && audit(more, catalog, vulnerabilities) != null) {
            return List.of();
        }
        libraries.putAll(more);
        return List.copyOf(more.keySet());
    }

    private static Map<String, Integer> bySeverity(List<Found> found) {
        Map<String, Integer> answer = new LinkedHashMap<>();
        CveScan.SEVERITY_ORDER
                .forEach(s -> answer.put(s, (int) found.stream().filter(f -> s.equals(f.severity)).count()));
        return answer;
    }

    /** Why a vulnerability that was asked for is not in any of the releases. */
    private static String notFound(String advisory, boolean libraries, boolean onlyCore) {
        if (advisory != null) {
            return advisory + ": not in these releases for the components in use";
        }
        if (libraries && onlyCore) {
            return "not a CVE of Camel itself, and none of the libraries that the core of Camel brings has it in these"
                   + " releases";
        }
        return "not a CVE of Camel itself, and "
               + (libraries
                       ? "none of the libraries that the components in use bring has it in these releases, so an upgrade of"
                         + " Camel does not change it"
                       : "the libraries are not checked");
    }

    /**
     * The vulnerabilities of the libraries of all the releases, looked up at once: they have most of them in common.
     */
    private static VulnerabilitySource lookup(
            List<Collection<MavenGav>> brought, VulnerabilitySource vulnerabilities) {
        List<Dependency> all = brought.stream().flatMap(Collection::stream)
                .map(g -> new Dependency(g.getGroupId(), g.getArtifactId(), g.getVersion())).distinct().toList();
        Map<String, List<OsvClient.Vulnerability>> found = vulnerabilities.queryBatch(all);
        String error = vulnerabilities.lastError();
        return new VulnerabilitySource() {
            @Override
            public Map<String, List<OsvClient.Vulnerability>> queryBatch(List<Dependency> entries) {
                Map<String, List<OsvClient.Vulnerability>> answer = new LinkedHashMap<>();
                entries.stream().map(Dependency::gav).filter(found::containsKey).forEach(g -> answer.put(g, found.get(g)));
                return answer;
            }

            @Override
            public String lastError() {
                return error;
            }
        };
    }

    /**
     * What the security advisories of Camel say about a vulnerability, such as
     * {@code of camel-ftp, fixed in 4.18.6 and 4.22.3}, or null when it is not one of Camel.
     */
    public static String ofCamel(String id, List<SecurityAdvisoryModel> advisories) {
        return advisories.stream().filter(a -> id.equalsIgnoreCase(a.getCve())).findFirst()
                .map(a -> "of " + String.join(", ", affects(a))
                          + (a.getFixed() != null ? ", fixed in " + a.getFixed() : ""))
                .orElse(null);
    }

    private static List<String> affects(SecurityAdvisoryModel a) {
        return a.getComponents() == null || a.getComponents().isEmpty() ? List.of("Apache Camel") : a.getComponents();
    }

    private record Found(
            String id, String severity, boolean camel, List<String> affects, String summary, List<String> aliases,
            Set<Integer> in) {

        Found(String id, String severity, boolean camel, List<String> affects, String summary, List<String> aliases) {
            this(id, severity, camel, affects, summary, aliases, new TreeSet<>());
        }

        boolean is(String other) {
            return id.equalsIgnoreCase(other) || aliases.stream().anyMatch(other::equalsIgnoreCase);
        }

        /** The index of the first release after one that has it that does not, or -1. */
        int fixed(int releases) {
            for (int i = in.iterator().next(); i < releases; i++) {
                if (!in.contains(i)) {
                    return i;
                }
            }
            return -1;
        }

        Cve cve(List<String> versions, List<String> newest) {
            int fixed = fixed(versions.size());
            String fixedIn = fixed > 0 ? versions.get(fixed) : null;
            String recommended = null;
            for (int i = fixed; i > 0 && i < versions.size() && recommended == null; i++) {
                if (!in.contains(i) && newest.contains(versions.get(i))) {
                    recommended = versions.get(i);
                }
            }
            return new Cve(
                    id, severity, camel, affects, summary, in.contains(0), in.contains(versions.size() - 1), fixedIn,
                    fixed > 0 ? in.stream().filter(i -> i > fixed).map(versions::get).toList() : List.of(), recommended);
        }
    }

    /** The vulnerabilities of the version in use that the target does not have. */
    public List<Cve> fixed() {
        return cves.stream().filter(c -> c.inUse() && !c.left()).toList();
    }

    /** The vulnerabilities of the target. */
    public List<Cve> left() {
        return cves.stream().filter(Cve::left).toList();
    }

    /** The first release after the version in use that has none of the vulnerabilities, or null when all have some. */
    public String firstWithout() {
        return releases.stream().skip(1).filter(r -> r.total() == 0).map(Release::version).findFirst().orElse(null);
    }

    /** Which release fixes all of the vulnerabilities, as sentences. */
    public String allFixed() {
        String first = firstWithout();
        if (first == null) {
            return "None of the releases checked fixes all of them.";
        }
        List<String> versions = releases.stream().map(Release::version).toList();
        List<String> still
                = releases.stream().filter(v -> v.total() > 0 && versions.indexOf(v.version()) > versions.indexOf(first))
                        .map(Release::version).toList();
        return "All of those found are " + fixed(first, still, still.size() == 1 ? "one of them" : "some of them")
               + upgradeTo(recommended);
    }

    /** "Since" tells that all the later releases have the fix, which a minor from before the patch release does not. */
    private String fixed(String first, List<String> still, String what) {
        if (still.isEmpty()) {
            return "fixed " + (later || !notChecked.isEmpty() ? "in" : "since") + " Camel " + first + ".";
        }
        return "fixed in Camel " + first + ", but not in all later releases: " + String.join(", ", still) + " still "
               + (still.size() == 1 ? "has " : "have ") + what + ".";
    }

    /** The recommendation as a sentence, after a space, or empty when there is none. */
    private String upgradeTo(String version) {
        if (version == null) {
            return "";
        }
        String line = Versions.lineOf(version);
        if (newer != null && line.equals(Versions.lineOf(newer))) {
            return " Upgrade to " + version + " or a later " + line + " release: the newest is " + newer + ".";
        }
        // Quarkus does not have a platform for every release
        return " Upgrade to " + version + ", the newest release of " + line
               + ("Quarkus".equals(runtime) ? " with a Quarkus platform." : ".");
    }

    /**
     * The answer in sentences, such as for an AI model: which release fixes each of the vulnerabilities, and which one
     * all of them.
     */
    public String answer() {
        String from = releases.get(0).version();
        String to = releases.get(releases.size() - 1).version();
        List<String> parts = new ArrayList<>();
        for (Cve c : cves) {
            String what = c.id() + " (" + String.join(", ", c.affects()) + "): ";
            if (c.fixedIn() == null) {
                parts.add(what + "not fixed in " + to + ".");
            } else {
                parts.add(what + fixed(c.fixedIn(), c.stillIn(), "it") + upgradeTo(c.recommended()));
            }
        }
        notFound.forEach((id, why) -> parts.add(id + ": " + why + "."));
        if (cves.size() > 1) {
            parts.add(allFixed());
        }
        parts.add("Releases checked: " + releases.stream().map(Release::version).collect(Collectors.joining(", ")) + ".");
        if (!notChecked.isEmpty()) {
            parts.add(notCheckedNote());
        }
        if (later) {
            parts.add("Releases after " + to + " were not checked.");
        }
        if (onlyIds) {
            parts.add(ONLY_IDS);
        }
        return String.join(" ", parts);
    }

    /** That a release before the one that is named as the first one with a fix can have it too, or null. */
    public String notCheckedNote() {
        return notChecked.isEmpty()
                ? null : "Not checked, so they can have a CVE or its fix: " + String.join(", ", notChecked) + ".";
    }

    /** The comparison as JSON. */
    public JsonObject toJson() {
        JsonObject doc = new JsonObject();
        if (runtime != null) {
            doc.put("runtime", runtime);
        }
        if (onlyIds) {
            // without numbers: a low one reads as if the release has no others
            doc.put("releasesChecked", new JsonArray(releases.stream().map(Release::version).toList()));
        } else {
            doc.put("releases", releasesToJson());
        }
        if (!notChecked.isEmpty()) {
            doc.put("releasesNotChecked", new JsonArray(notChecked));
        }
        // an empty list reads as if there are no others
        if (!onlyIds || !fixed().isEmpty()) {
            doc.put("fixed", toJson(fixed()));
        }
        if (!onlyIds || !left().isEmpty()) {
            doc.put("left", toJson(left()));
        }
        if (!notFound.isEmpty()) {
            doc.put("notFound", new JsonObject(notFound));
        }
        if (withoutLibs != null) {
            doc.put("withoutLibraries", withoutLibs);
        }
        if (!pinned.isEmpty()) {
            doc.put("versionFromProject", new JsonArray(pinned));
        }
        if (!managedBy.isEmpty()) {
            doc.put("managedBy", new JsonArray(managedBy));
        }
        return doc;
    }

    private JsonArray releasesToJson() {
        JsonArray list = new JsonArray();
        for (Release r : releases) {
            JsonObject o = new JsonObject();
            o.put("version", r.version());
            if (r.runtime() != null) {
                o.put("runtimeVersion", r.runtime());
            }
            o.put("total", r.total());
            o.put("camel", r.camel());
            if (withoutLibs == null) {
                o.put("libraries", r.libraries());
            }
            r.bySeverity().forEach((severity, n) -> o.put(severity.toLowerCase(Locale.ROOT), n));
            if (r != releases.get(0)) {
                // what an AI model counts wrongly in the lists
                o.put("fixed", r.totalFixed());
                JsonObject fixed = new JsonObject();
                r.fixed().forEach((severity, n) -> fixed.put(severity.toLowerCase(Locale.ROOT), n));
                o.put("fixedBySeverity", fixed);
            }
            list.add(o);
        }
        return list;
    }

    private static JsonArray toJson(List<Cve> cves) {
        JsonArray list = new JsonArray();
        for (Cve c : cves) {
            JsonObject o = new JsonObject();
            o.put("cve", c.id());
            o.put("severity", c.severity());
            o.put(c.camel() ? "components" : "libraries", new JsonArray(c.affects()));
            if (c.fixedIn() != null) {
                o.put("fixedIn", c.fixedIn());
            }
            if (!c.stillIn().isEmpty()) {
                o.put("stillIn", new JsonArray(c.stillIn()));
            }
            if (c.recommended() != null) {
                o.put("recommended", c.recommended());
            }
            if (!c.inUse()) {
                o.put("new", true);
            }
            if (c.summary() != null) {
                o.put("summary", c.summary());
            }
            list.add(o);
        }
        return list;
    }
}
