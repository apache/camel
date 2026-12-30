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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
 */
public record UpgradeCves(
        List<Release> releases, List<Cve> cves, Map<String, String> notFound, String withoutLibs, Set<String> pinned,
        Set<String> managedBy, String runtime, boolean onlyIds) {

    /** Goes with an answer about some vulnerabilities only, as the numbers of a release then look like all it has. */
    public static final String ONLY_IDS = "Only these CVEs were checked: the releases can have others.";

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
     * @param id       the CVE, or the id of the record when it has none
     * @param severity CRITICAL, HIGH, MEDIUM, LOW or UNKNOWN
     * @param camel    whether it is of Camel, rather than of a third-party library
     * @param affects  the Camel components or the libraries
     * @param summary  what it is about, may be null
     * @param inUse    whether the version in use has it
     * @param left     whether the target has it
     * @param fixedIn  the first of the releases after one that has it that does not, null when there is none
     */
    public record Cve(
            String id, String severity, boolean camel, List<String> affects, String summary, boolean inUse,
            boolean left, String fixedIn) {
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
        List<Collection<MavenGav>> brought = new ArrayList<>();
        List<List<CveFinding>> libraries = new ArrayList<>();
        String without = null;
        List<String> versions;
        try {
            versions = resolver.releases(from, to, known);
        } catch (Exception e) {
            without = UpgradeLibraries.describe(e, to);
            versions = releases(from, to, known);
        }
        List<String> runtimes = new ArrayList<>();
        for (int i = 0; i < versions.size() && without == null; i++) {
            String version = versions.get(i);
            try {
                runtimes.add(resolver.runtimeVersion(version));
                brought.add(UpgradeLibraries.libraries(version, artifacts, pinned, leftOut, resolver).values());
            } catch (Exception e) {
                without = UpgradeLibraries.describe(e, version);
            }
        }
        if (without == null) {
            VulnerabilitySource all = lookup(brought, vulnerabilities);
            without = all.lastError();
            brought.forEach(gavs -> libraries.add(UpgradeLibraries.audit(gavs, catalog, all).findings()));
        }
        if (without != null) {
            // numbers of some releases only cannot be compared
            libraries.clear();
        }

        // the vulnerabilities by id, with the index of the releases that have them
        Map<String, Found> found = new LinkedHashMap<>();
        for (int i = 0; i < versions.size(); i++) {
            for (SecurityAdvisoryModel a : UpgradeReport.affecting(versions.get(i), artifacts, advisories)) {
                found.computeIfAbsent(a.getCve(), k -> new Found(
                        k, CveScan.normalizeSeverity(a.getSeverity()), true, affects(a), a.getSummary(), List.of())).in.add(i);
            }
            if (!libraries.isEmpty()) {
                for (CveFinding f : libraries.get(i)) {
                    found.computeIfAbsent(f.canonicalId(), k -> new Found(
                            k, f.severity(), false, f.affectedGavs().stream().map(CveScan::ga).distinct().toList(),
                            f.summary(), f.aliases())).in.add(i);
                }
            }
        }
        Map<String, String> notFound = new LinkedHashMap<>();
        if (!ids.isEmpty()) {
            Set<String> keep = new LinkedHashSet<>();
            for (String id : ids) {
                List<String> same = found.values().stream().filter(f -> f.is(id)).map(f -> f.id).toList();
                if (same.isEmpty()) {
                    String advisory = ofCamel(id, advisories);
                    notFound.put(id.toUpperCase(Locale.ROOT), notFound(advisory, !libraries.isEmpty(), artifacts.isEmpty()));
                }
                keep.addAll(same);
            }
            found.keySet().retainAll(keep);
        }

        int last = versions.size() - 1;
        List<String> all = versions;
        List<Cve> cves = new ArrayList<>(found.values().stream().map(f -> f.cve(all)).toList());
        cves.sort(Comparator.comparing(Cve::left).reversed().thenComparingInt(c -> CveScan.severityIndex(c.severity()))
                .thenComparing(Cve::id));
        List<Release> releases = new ArrayList<>();
        for (int i = 0; i <= last; i++) {
            int index = i;
            List<Found> has = found.values().stream().filter(f -> f.in.contains(index)).toList();
            List<Found> gone = found.values().stream().filter(f -> f.in.contains(0) && !f.in.contains(index)).toList();
            int camel = (int) has.stream().filter(f -> f.camel).count();
            releases.add(new Release(
                    versions.get(i), without == null ? runtimes.get(i) : null, camel, has.size() - camel, bySeverity(has),
                    bySeverity(gone)));
        }
        return new UpgradeCves(
                releases, cves, notFound, without, leftOut, managedBy, resolver.runtimeName(), !ids.isEmpty());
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

        Cve cve(List<String> versions) {
            String fixedIn = null;
            for (int i = in.iterator().next(); i < versions.size() && fixedIn == null; i++) {
                if (!in.contains(i)) {
                    fixedIn = versions.get(i);
                }
            }
            return new Cve(
                    id, severity, camel, affects, summary, in.contains(0), in.contains(versions.size() - 1), fixedIn);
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
            if (!c.left()) {
                parts.add(what + "fixed in Camel " + c.fixedIn() + ".");
            } else {
                parts.add(what + (c.fixedIn() != null
                        ? "Camel " + c.fixedIn() + " does not have it, but " + to + " has it." : "not fixed in " + to + "."));
            }
        }
        notFound.forEach((id, why) -> parts.add(id + ": " + why + "."));
        if (!cves.isEmpty()) {
            String first = firstWithout();
            parts.add(first != null
                    ? "The first release after " + from + " that fixes all of those found is Camel " + first + "."
                    : "None of the releases checked fixes all of them.");
        }
        parts.add("Releases checked: " + releases.stream().map(Release::version).collect(Collectors.joining(", ")) + ".");
        if (onlyIds) {
            parts.add(ONLY_IDS);
        }
        return String.join(" ", parts);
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
        doc.put("fixed", toJson(fixed()));
        doc.put("left", toJson(left()));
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
