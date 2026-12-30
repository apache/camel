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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.cve.CveAudit;
import org.apache.camel.catalog.cve.CveFinding;
import org.apache.camel.catalog.cve.CveScan;
import org.apache.camel.catalog.cve.Dependency;
import org.apache.camel.catalog.cve.VulnerabilitySource;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.model.ReleaseModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * What an upgrade to a newer Camel version changes in the third-party libraries that the Camel components in use bring:
 * those that take a major step, and the known vulnerabilities that go away, or are left.
 *
 * @param skipped   why the libraries are not compared, null when they are
 * @param libraries how many libraries the target brings
 * @param changed   how many of the libraries of the version in use have another version in the target
 * @param steps     the libraries with another major version in the target
 * @param cves      the known vulnerabilities, null when they could not be looked up
 * @param cveError  why the vulnerabilities could not be looked up, null when they were
 * @param pinned    the libraries that the project gives a version itself, which are left out
 * @param managedBy the BOMs and parents of the project that can give the libraries another version
 * @param runtime   the runtime that gives libraries a version, with its version in use and the one that goes with the
 *                  target, such as {@code Spring Boot 4.1.1 -> 4.2.0}, or null
 */
public record UpgradeLibraries(
        String skipped, int libraries, int changed, List<Step> steps, Cves cves, String cveError, Set<String> pinned,
        Set<String> managedBy, String runtime) {

    /**
     * The libraries of a group that go from one major version to another together.
     *
     * @param groupId     the group
     * @param artifactIds the artifacts, sorted
     * @param from        the version that the Camel version in use brings
     * @param to          the version that the target brings
     */
    public record Step(String groupId, List<String> artifactIds, String from, String to) {

        /** The library, such as {@code org.springframework:spring-core (+3)}. */
        public String label() {
            return groupId + ":" + artifactIds.get(0) + (artifactIds.size() > 1 ? " (+" + (artifactIds.size() - 1) + ")" : "");
        }
    }

    /**
     * The known vulnerabilities of the libraries.
     *
     * @param fixed the ones of the version in use that the target does not have
     * @param left  the ones of the target, the worst first
     */
    public record Cves(List<CveFinding> fixed, List<CveFinding> left) {
    }

    /** Tells which libraries the Camel artifacts bring in a Camel release, from the Maven repositories. */
    @FunctionalInterface
    public interface Resolver {

        /** The artifacts that some Camel artifacts, such as camel-kafka, bring in a Camel release, with themselves. */
        List<MavenGav> collect(String version, Set<String> artifacts) throws Exception;

        /** The runtime that gives libraries a version, such as Spring Boot, or null when only Camel does. */
        default String runtimeName() {
            return null;
        }

        /** The version of the runtime that goes with a Camel release, or null when there is no such runtime. */
        default String runtimeVersion(String version) throws Exception {
            return null;
        }

        /** The releases to compare, from the version in use to the target. */
        default List<String> releases(String from, String to, List<ReleaseModel> known) throws Exception {
            return UpgradeCves.releases(from, to, known);
        }
    }

    /** The libraries of a release cannot be compared. The message can be shown to the user. */
    public static class NotAvailableException extends Exception {
        public NotAvailableException(String message) {
            super(message);
        }
    }

    /**
     * What to tell when the libraries of a release cannot be read. Not the message of other exceptions, which can list
     * the repository URLs: they can have credentials.
     */
    public static String describe(Exception e, String version) {
        if (e instanceof NotAvailableException) {
            return e.getMessage();
        }
        String answer = "The libraries of Camel " + version + " could not be read from the Maven repositories";
        for (Throwable t = e; t != null && t != t.getCause(); t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains("HTTP Status: 429")) {
                return answer + ", which refuse more requests for now (HTTP 429): try again later";
            }
        }
        return answer;
    }

    /** The libraries were not compared. */
    public static UpgradeLibraries skipped(String why) {
        return new UpgradeLibraries(why, 0, 0, List.of(), null, null, Set.of(), Set.of(), null);
    }

    /**
     * Compares the libraries that the Camel artifacts bring in the two versions.
     *
     * @param  artifacts       the Camel artifacts the project uses, such as camel-kafka
     * @param  pinned          the {@code groupId:artifactId} that the project gives a version itself: an upgrade of
     *                         Camel does not change them
     * @param  managedBy       the BOMs and parents of the project that can give the libraries another version
     * @param  resolver        reads the libraries from the Maven repositories
     * @param  catalog         the catalog
     * @param  vulnerabilities where the known vulnerabilities come from
     * @throws Exception       when the Maven repositories do not have one of the Camel versions, or cannot be reached
     */
    public static UpgradeLibraries of(
            String from, String to, Set<String> artifacts, Set<String> pinned, Set<String> managedBy, Resolver resolver,
            CamelCatalog catalog, VulnerabilitySource vulnerabilities)
            throws Exception {
        Set<String> leftOut = new TreeSet<>();
        Map<String, MavenGav> before = libraries(from, artifacts, pinned, leftOut, resolver);
        Map<String, MavenGav> after = libraries(to, artifacts, pinned, leftOut, resolver);

        int changed = 0;
        Map<List<String>, List<String>> major = new LinkedHashMap<>();
        for (Map.Entry<String, MavenGav> e : before.entrySet()) {
            MavenGav old = e.getValue();
            MavenGav now = after.get(e.getKey());
            if (now == null || now.getVersion().equals(old.getVersion())) {
                continue;
            }
            changed++;
            if (Versions.majorStep(old.getVersion(), now.getVersion())) {
                major.computeIfAbsent(List.of(old.getGroupId(), old.getVersion(), now.getVersion()), k -> new ArrayList<>())
                        .add(old.getArtifactId());
            }
        }
        List<Step> steps = major.entrySet().stream()
                .map(e -> new Step(e.getKey().get(0), e.getValue(), e.getKey().get(1), e.getKey().get(2))).toList();

        CveAudit.Result old = audit(before.values(), catalog, vulnerabilities);
        CveAudit.Result now = old.osvError() == null ? audit(after.values(), catalog, vulnerabilities) : old;
        Cves cves = null;
        if (now.osvError() == null) {
            Set<String> left = now.findings().stream().map(CveFinding::canonicalId).collect(Collectors.toSet());
            cves = new Cves(
                    old.findings().stream().filter(f -> !left.contains(f.canonicalId())).toList(), now.findings());
        }
        return new UpgradeLibraries(
                null, after.size(), changed, steps, cves, now.osvError(), leftOut, managedBy,
                resolver.runtimeName() == null
                        ? null
                        : resolver.runtimeName() + " " + resolver.runtimeVersion(from) + " -> "
                          + resolver.runtimeVersion(to));
    }

    /** The libraries by {@code groupId:artifactId}, without those of Camel and those the project gives a version. */
    static Map<String, MavenGav> libraries(
            String version, Set<String> artifacts, Set<String> pinned, Set<String> leftOut, Resolver resolver)
            throws Exception {
        Map<String, MavenGav> answer = new TreeMap<>();
        boolean known = false;
        for (MavenGav gav : resolver.collect(version, artifacts)) {
            String ga = gav.getGroupId() + ":" + gav.getArtifactId();
            if (Versions.isCamel(gav.getGroupId())) {
                // a dependency of camel-core, so its POM was found
                known |= "camel-api".equals(gav.getArtifactId());
            } else if (pinned.contains(ga)) {
                leftOut.add(ga);
            } else {
                answer.putIfAbsent(ga, gav);
            }
        }
        if (!known) {
            throw new NotAvailableException("The Maven repositories do not have Camel " + version);
        }
        return answer;
    }

    static CveAudit.Result audit(
            Collection<MavenGav> libraries, CamelCatalog catalog, VulnerabilitySource vulnerabilities) {
        List<Dependency> deps = libraries.stream()
                .map(g -> new Dependency(g.getGroupId(), g.getArtifactId(), g.getVersion())).toList();
        return CveAudit.audit(deps, Map.of(), Set.of(), Map.of(), null, catalog, List.of(), vulnerabilities);
    }

    /** How many there are of each severity, such as {@code 2 critical, 5 high}. */
    public static String counts(List<CveFinding> findings) {
        return bySeverity(findings).entrySet().stream().map(e -> e.getValue() + " " + e.getKey())
                .collect(Collectors.joining(", "));
    }

    private static Map<String, Integer> bySeverity(List<CveFinding> findings) {
        Map<String, Integer> answer = new LinkedHashMap<>();
        for (String severity : CveScan.SEVERITY_ORDER) {
            int n = (int) findings.stream().filter(f -> severity.equals(f.severity())).count();
            if (n > 0) {
                answer.put(severity.toLowerCase(), n);
            }
        }
        return answer;
    }

    /** The comparison as JSON. The vulnerabilities that the upgrade fixes are counted, and those left are listed. */
    public JsonObject toJson() {
        JsonObject doc = new JsonObject();
        if (skipped != null) {
            doc.put("skipped", skipped);
            return doc;
        }
        if (runtime != null) {
            doc.put("runtime", runtime);
        }
        doc.put("total", libraries);
        doc.put("changed", changed);
        JsonArray list = new JsonArray();
        for (Step s : steps) {
            JsonObject o = new JsonObject();
            o.put("groupId", s.groupId());
            o.put("artifactIds", new JsonArray(s.artifactIds()));
            o.put("from", s.from());
            o.put("to", s.to());
            list.add(o);
        }
        doc.put("majorSteps", list);
        if (cves != null) {
            JsonObject o = new JsonObject();
            o.put("fixed", cves.fixed().size());
            o.put("fixedBySeverity", new JsonObject(bySeverity(cves.fixed())));
            list = new JsonArray();
            for (CveFinding f : cves.left()) {
                JsonObject cve = new JsonObject();
                cve.put("cve", f.canonicalId());
                cve.put("severity", f.severity());
                cve.put("libraries", new JsonArray(f.affectedGavs()));
                if (f.summary() != null) {
                    cve.put("summary", f.summary());
                }
                list.add(cve);
            }
            o.put("leftCount", cves.left().size());
            o.put("leftBySeverity", new JsonObject(bySeverity(cves.left())));
            o.put("left", list);
            doc.put("cves", o);
        }
        if (cveError != null) {
            doc.put("cveError", cveError);
        }
        if (!pinned.isEmpty()) {
            doc.put("versionFromProject", new JsonArray(pinned));
        }
        if (!managedBy.isEmpty()) {
            doc.put("managedBy", new JsonArray(managedBy));
        }
        return doc;
    }
}
