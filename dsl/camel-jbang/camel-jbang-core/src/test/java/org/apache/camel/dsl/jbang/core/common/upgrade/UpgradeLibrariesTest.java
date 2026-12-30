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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.catalog.cve.Dependency;
import org.apache.camel.catalog.cve.OsvClient;
import org.apache.camel.catalog.cve.VulnerabilitySource;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.model.ReleaseModel;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The third-party libraries and the vulnerabilities before and after an upgrade, with made-up Maven repositories and
 * vulnerabilities.
 */
class UpgradeLibrariesTest {

    // the libraries by Camel version
    private final Map<String, List<String>> repository = new HashMap<>();
    // the vulnerabilities by library
    private final Map<String, List<OsvClient.Vulnerability>> known = new HashMap<>();
    private final List<String> collected = new ArrayList<>();
    private String osvError;

    @BeforeEach
    void setUp() {
        repository.put("4.18.2", List.of("org.a:client:3.9.2", "org.s:core:6.2.17", "org.s:beans:6.2.17", "org.b:same:1.0",
                "org.b:patch:1.0.1", "org.b:gone:1.0", "org.p:pinned:1.0"));
        repository.put("4.18.3", List.of("org.a:client:3.9.3", "org.s:core:6.2.18"));
        repository.put("4.24.0", List.of("org.a:client:4.4.0", "org.s:core:7.1.0", "org.s:beans:7.1.0", "org.b:same:1.0",
                "org.b:patch:1.0.2", "org.b:added:2.0", "org.p:pinned:2.0"));
        vulnerable("org.a:client:3.9.2", "CVE-1", "HIGH");
        vulnerable("org.a:client:3.9.2", "CVE-2", "MODERATE");
        vulnerable("org.a:client:3.9.3", "CVE-2", "MODERATE");
        vulnerable("org.b:same:1.0", "CVE-3", "CRITICAL");
        vulnerable("org.b:added:2.0", "CVE-4", "LOW");
        vulnerable("org.p:pinned:1.0", "CVE-5", "HIGH");
    }

    @Test
    void majorStepsAreGrouped() throws Exception {
        UpgradeLibraries libraries = libraries();

        assertThat(libraries.steps()).extracting(UpgradeLibraries.Step::label, UpgradeLibraries.Step::from,
                UpgradeLibraries.Step::to).containsExactly(
                        tuple("org.a:client", "3.9.2", "4.4.0"),
                        tuple("org.s:beans (+1)", "6.2.17", "7.1.0"));
        assertThat(libraries.libraries()).isEqualTo(6);
        assertThat(libraries.changed()).isEqualTo(4);
        assertThat(libraries.pinned()).containsExactly("org.p:pinned");
        assertThat(collected).containsExactly("4.18.2", "4.24.0");
    }

    @Test
    void theVulnerabilitiesOfTheLibraries() throws Exception {
        UpgradeLibraries libraries = libraries();

        assertThat(libraries.cves().fixed()).extracting(f -> f.canonicalId()).containsExactly("CVE-1", "CVE-2");
        assertThat(libraries.cves().left()).extracting(f -> f.canonicalId()).containsExactly("CVE-3", "CVE-4");
        assertThat(UpgradeLibraries.counts(libraries.cves().fixed())).isEqualTo("1 high, 1 medium");
        JsonObject cves = libraries.toJson().getMap("cves");
        assertThat(cves).containsEntry("fixed", 2);
    }

    @Test
    void theVulnerabilitiesCannotBeLookedUp() throws Exception {
        osvError = "OSV.dev could not be reached";

        UpgradeLibraries libraries = libraries();

        assertThat(libraries.steps()).hasSize(2);
        assertThat(libraries.cves()).isNull();
        assertThat(libraries.toJson()).containsEntry("cveError", osvError).doesNotContainKey("cves");
    }

    @Test
    void aVersionThatTheRepositoriesDoNotHave() {
        repository.remove("4.24.0");

        assertThatThrownBy(this::libraries).hasMessage("The Maven repositories do not have Camel 4.24.0");
    }

    @Test
    void whyTheLibrariesCannotBeRead() {
        Exception limited = new Exception(
                "Failed at https://user:secret@acme.com/repo", new Exception("from/to central: HTTP Status: 429"));

        assertThat(UpgradeLibraries.describe(limited, "4.24.0")).contains("Camel 4.24.0", "HTTP 429", "try again later")
                .doesNotContain("secret");
        assertThat(UpgradeLibraries.describe(new Exception("https://user:secret@acme.com/repo"), "4.24.0"))
                .isEqualTo("The libraries of Camel 4.24.0 could not be read from the Maven repositories");
    }

    @Test
    void theReleasesOnTheWay() {
        List<ReleaseModel> releases = List.of(release("4.18.1", "lts"), release("4.18.2", "lts"), release("4.18.10", "lts"),
                release("4.18.3", "lts"), release("4.19.0", null), release("4.22.0", "lts"), release("4.22.3", "lts"),
                release("4.24.0", null), release("4.25.0", null));

        assertThat(UpgradeCves.releases("4.18.2", "4.18.10", releases)).containsExactly("4.18.2", "4.18.3", "4.18.10");
        assertThat(UpgradeCves.releases("4.18.2", "4.24.0", releases))
                .containsExactly("4.18.2", "4.18.3", "4.18.10", "4.22.3", "4.24.0");
        assertThat(UpgradeCves.releases("4.18.10", "4.22.0", releases)).containsExactly("4.18.10", "4.22.0");
        assertThat(UpgradeCves.releases("4.24.0", "4.24.0", releases)).containsExactly("4.24.0");
        // a release that is not known yet
        assertThat(UpgradeCves.releases("4.24.0", "4.24.1", releases)).containsExactly("4.24.0", "4.24.1");
    }

    @Test
    void theVulnerabilitiesOfEachRelease() {
        UpgradeCves cves = cves(List.of());

        assertThat(cves.releases()).extracting(UpgradeCves.Release::version, UpgradeCves.Release::camel,
                UpgradeCves.Release::libraries).containsExactly(
                        tuple("4.18.2", 1, 3),
                        tuple("4.18.3", 0, 1),
                        tuple("4.24.0", 0, 2));
        assertThat(cves.releases().get(0).bySeverity()).containsEntry("CRITICAL", 1).containsEntry("HIGH", 2)
                .containsEntry("MEDIUM", 1).containsEntry("LOW", 0);
        // CVE-3 is fixed in 4.18.3 only, and CVE-2 stays there
        assertThat(cves.releases()).extracting(UpgradeCves.Release::totalFixed).containsExactly(0, 3, 3);
        assertThat(cves.releases().get(1).fixed()).containsEntry("CRITICAL", 1).containsEntry("LOW", 0);
        assertThat(cves.toJson()).containsKey("releases").doesNotContainKey("releasesChecked");
        assertThat(cves.fixed()).extracting(UpgradeCves.Cve::id, UpgradeCves.Cve::fixedIn).containsExactly(
                tuple("CVE-1", "4.18.3"),
                tuple("CVE-9", "4.18.3"),
                tuple("CVE-2", "4.24.0"));
        // CVE-3 is not in 4.18.3, but again in the target, and CVE-4 comes with the target
        assertThat(cves.left()).extracting(UpgradeCves.Cve::id, UpgradeCves.Cve::fixedIn, UpgradeCves.Cve::inUse)
                .containsExactly(
                        tuple("CVE-3", "4.18.3", true),
                        tuple("CVE-4", null, false));
    }

    @Test
    void someVulnerabilities() {
        // also by an alias
        UpgradeCves cves = cves(List.of("cve-1", "GHSA-CVE-3", "CVE-2020-1"));

        assertThat(cves.cves()).extracting(UpgradeCves.Cve::id).containsExactly("CVE-3", "CVE-1");
        assertThat(cves.releases()).extracting(UpgradeCves.Release::total).containsExactly(2, 0, 1);
        assertThat(cves.notFound()).containsOnlyKeys("CVE-2020-1");
        assertThat(cves.firstWithout()).isEqualTo("4.18.3");
        assertThat(cves.answer()).isEqualTo("CVE-3 (org.b:same): Camel 4.18.3 does not have it, but 4.24.0 has it. CVE-1"
                                            + " (org.a:client): fixed in Camel 4.18.3. CVE-2020-1: not a CVE of Camel itself,"
                                            + " and none of the libraries that the components in use bring has it in"
                                            + " these releases, so an upgrade of Camel does not change it. The first release after 4.18.2 that fixes all of"
                                            + " those found is Camel 4.18.3. Releases checked: 4.18.2, 4.18.3, 4.24.0."
                                            + " Only these CVEs were checked: the releases can have others.");
        assertThat(cves.toJson()).containsEntry("releasesChecked", List.of("4.18.2", "4.18.3", "4.24.0"))
                .doesNotContainKey("releases");
    }

    @Test
    void onlyThoseOfCamelWithoutTheLibraries() {
        repository.remove("4.18.3");

        UpgradeCves cves = cves(List.of());

        // not the numbers of some releases only
        assertThat(cves.withoutLibs()).isEqualTo("The Maven repositories do not have Camel 4.18.3");
        assertThat(cves.cves()).extracting(UpgradeCves.Cve::id).containsExactly("CVE-9");
        assertThat(cves.toJson()).containsKey("withoutLibraries");
        assertThat(cves(List.of("CVE-1")).answer())
                .contains("CVE-1: not a CVE of Camel itself, and the libraries are not checked.");
    }

    private UpgradeLibraries libraries() throws Exception {
        return UpgradeLibraries.of("4.18.2", "4.24.0", Set.of("camel-kafka", "camel-test-junit6"), Set.of("org.p:pinned"),
                Set.of(), this::collect, new DefaultCamelCatalog(), source());
    }

    private UpgradeCves cves(List<String> ids) {
        return UpgradeCves.of("4.18.2", "4.24.0", List.of(release("4.18.3", "lts")), ids, Set.of("camel-kafka"),
                List.of(advisory()),
                Set.of("org.p:pinned"), Set.of(), this::collect, new DefaultCamelCatalog(), source());
    }

    private List<MavenGav> collect(String version, Set<String> artifacts) {
        collected.add(version);
        List<MavenGav> answer = new ArrayList<>();
        if (repository.containsKey(version)) {
            answer.add(MavenGav.parseGav("org.apache.camel:camel-api:" + version));
            repository.get(version).forEach(g -> answer.add(MavenGav.parseGav(g)));
        }
        return answer;
    }

    private VulnerabilitySource source() {
        return new VulnerabilitySource() {
            @Override
            public Map<String, List<OsvClient.Vulnerability>> queryBatch(List<Dependency> entries) {
                Map<String, List<OsvClient.Vulnerability>> answer = new HashMap<>();
                entries.stream().filter(d -> known.containsKey(d.gav())).forEach(d -> answer.put(d.gav(), known.get(d.gav())));
                return osvError == null ? answer : Map.of();
            }

            @Override
            public String lastError() {
                return osvError;
            }
        };
    }

    private void vulnerable(String gav, String cve, String severity) {
        known.computeIfAbsent(gav, k -> new ArrayList<>()).add(new OsvClient.Vulnerability(
                "GHSA-" + cve, "About " + cve, null, severity, null, null, List.of(cve), List.of()));
    }

    private static ReleaseModel release(String version, String kind) {
        ReleaseModel release = new ReleaseModel();
        release.setVersion(version);
        release.setKind(kind);
        return release;
    }

    @Test
    void aVulnerabilityOfAnotherComponent() {
        UpgradeCves cves
                = UpgradeCves.of("4.18.2", "4.24.0", List.of(), List.of("CVE-9"), Set.of("camel-sql"), List.of(advisory()),
                        Set.of(), Set.of(), this::collect, new DefaultCamelCatalog(), source());

        assertThat(cves.notFound()).containsEntry("CVE-9",
                "of camel-kafka, fixed in 4.18.3: not in these releases for the components in use");
    }

    private static SecurityAdvisoryModel advisory() {
        SecurityAdvisoryModel advisory = new SecurityAdvisoryModel();
        advisory.setCve("CVE-9");
        advisory.setSeverity("HIGH");
        advisory.setComponents(List.of("camel-kafka"));
        advisory.setAffected("From 4.18.0 before 4.18.3");
        advisory.setFixed("4.18.3");
        return advisory;
    }
}
