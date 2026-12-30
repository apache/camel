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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.quarkiverse.mcp.server.ToolCallException;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.catalog.cve.Dependency;
import org.apache.camel.catalog.cve.OsvClient;
import org.apache.camel.catalog.cve.VulnerabilitySource;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.tooling.maven.MavenDownloader;
import org.apache.camel.tooling.maven.MavenDownloaderImpl;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-29024: camel_migration_check, with the data of the catalog and nothing downloaded.
 */
class UpgradeCheckToolsTest {

    @TempDir
    Path project;

    @TempDir
    Path repository;

    private final List<String> downloaded = new ArrayList<>();
    private boolean vulnerable;
    private String libraryFixedIn = "4.18.3";
    private final UpgradeCheckTools tools = new UpgradeCheckTools() {
        @Override
        String cliVersion() {
            return "4.25.0-SNAPSHOT";
        }

        @Override
        Path pom(MavenGav gav) {
            Path pom = repository.resolve(gav.getArtifactId() + "-" + gav.getVersion() + ".pom");
            return Files.exists(pom) ? pom : null;
        }

        @Override
        MavenDownloader downloader() {
            return new MavenDownloaderImpl() {
                @Override
                public List<MavenGav> collectArtifacts(
                        List<String> gavs, List<String> boms, Set<String> repos, boolean snapshots) {
                    String version = MavenGav.parseGav(gavs.get(0)).getVersion();
                    return List.of(MavenGav.parseGav("org.apache.camel:camel-api:" + version),
                            MavenGav.parseGav(
                                    "org.a:client:" + (Versions.compare(version, libraryFixedIn) < 0 ? "1.0" : "1.1")));
                }
            };
        }

        @Override
        VulnerabilitySource vulnerabilities() {
            return new VulnerabilitySource() {
                @Override
                public Map<String, List<OsvClient.Vulnerability>> queryBatch(List<Dependency> entries) {
                    return vulnerable && entries.stream().anyMatch(d -> "org.a:client:1.0".equals(d.gav()))
                            ? Map.of("org.a:client:1.0", List.of(new OsvClient.Vulnerability(
                                    "GHSA-1", "About CVE-1", null, "HIGH", null, null, List.of("CVE-1"), List.of())))
                            : Map.of();
                }

                @Override
                public String lastError() {
                    return vulnerable ? null : "not reachable";
                }
            };
        }

        @Override
        CamelCatalog loadCatalog(String version) {
            downloaded.add(version);
            return new DefaultCamelCatalog(true);
        }
    };

    @BeforeEach
    void setUp() throws Exception {
        tools.catalogService = new CatalogService();
        pom("<properties><camel.version>4.18.2</camel.version></properties>",
                "org.apache.camel.springboot", "camel-kafka-starter");
    }

    @Test
    void theOverviewHasTheTitlesOfTheNotes() {
        JsonObject answer = check("4.24.0", null);

        assertThat(answer).containsEntry("from", "4.18.2").containsEntry("to", "4.24.0")
                .containsEntry("versionFrom", "property camel.version in pom.xml")
                .containsEntry("runtime", "spring-boot").containsEntry("needsNewerJava", true)
                .doesNotContainKey("warning");
        assertThat((JsonArray) answer.get("artifacts")).contains("camel-kafka");
        assertThat((JsonArray) answer.get("advisories")).isNotEmpty();
        assertThat(notes(answer, "notes")).isNotEmpty()
                .allSatisfy(n -> assertThat(n).containsOnlyKeys("impact", "release", "title"));
        assertThat(notes(answer, "camelBreakingNotes")).isNotEmpty()
                .allSatisfy(n -> assertThat(n).containsEntry("impact", "breaking"));
        assertThat(answer.getInteger("otherCamelNotes")).isPositive();
        assertThat(answer.getString("nextStep")).contains("filter").contains("camel_migration_recipes");
        assertThat(downloaded).isEmpty();
    }

    @Test
    void theFilterGivesTheTextOfTheNotes() {
        JsonObject answer = check("4.24.0", "Camel-Kafka");

        List<JsonObject> notes = notes(answer, "notes");
        assertThat(notes).hasSize(10).allSatisfy(n -> assertThat(n).containsKeys("title", "text", "url"));
        assertThat(notes.size() + notes(answer, "moreNotes").size()).isEqualTo(answer.getInteger("found"));
        assertThat(notes(answer, "moreNotes")).allSatisfy(n -> assertThat(n).doesNotContainKey("text"));
        assertThat(answer).doesNotContainKey("advisories");

        assertThat(check("4.24.0", "nothing-has-this")).containsEntry("found", 0)
                .hasEntrySatisfying("nextStep", v -> assertThat(v).asString().contains("camel_migration_guide_search"));
    }

    @Test
    void theFilterSearchesTheTextOfTheNotes() {
        // a header of the project: only in the text of the note about the renamed headers
        JsonObject answer = check("4.24.0", "CamelKafkaKey");
        assertThat(notes(answer, "notes")).isNotEmpty()
                .allSatisfy(n -> assertThat(n.getString("text")).containsIgnoringCase("CamelKafkaKey"))
                .anySatisfy(n -> assertThat(n.getString("title")).contains("header names renamed"));

        // what an AI agent looked for, in the text of the notes about Kafka and Camel itself
        assertThat(notes(check("4.24.0", "kafka.KEY"), "notes")).isNotEmpty();
        assertThat(notes(check("4.24.0", "regexTokenize"), "notes"))
                .anySatisfy(n -> assertThat(n.getString("title")).contains("Tokenize"));
        assertThat(notes(check("4.24.0", "tokenize regex"), "notes"))
                .anySatisfy(n -> assertThat(n.getString("title")).contains("Tokenize"));

        // the component and a word of the text, in the form of a title
        assertThat(notes(check("4.24.0", "camel-kafka - CamelKafkaKey"), "notes")).isNotEmpty();

        // the notes with the term in the title or the component are first
        assertThat(notes(check("4.24.0", "camel-kafka"), "notes").get(0).getString("title")).contains("camel-kafka");

        // an impact is not searched in the text
        assertThat(notes(check("4.24.0", "breaking"), "notes"))
                .allSatisfy(n -> assertThat(n.getString("impact")).isEqualTo("breaking"));
    }

    @Test
    void theProjectIsOnTheTargetVersionAlready() throws Exception {
        pom("<properties><camel.version>4.24.0</camel.version></properties>",
                "org.apache.camel.springboot", "camel-kafka-starter");

        for (String filter : new String[] { null, "camel-kafka" }) {
            JsonObject answer = check("4.24.0", filter);
            assertThat(answer.getString("nextStep")).startsWith("The project is on Camel 4.24.0 already")
                    .contains("currentVersion").doesNotContain("targetVersion");
            assertThat(answer).doesNotContainKey("tests");
        }
        assertThat(check(null, null).getString("nextStep")).contains("give targetVersion");

        // the version before the upgrade gives the notes
        JsonObject answer
                = tools.camel_migration_check(null, project.toString(), "4.24.0", "4.18.2", "camel-kafka", null);
        assertThat(notes(answer, "notes")).isNotEmpty();
    }

    @Test
    void theLibrariesAndTheVulnerabilities() throws Exception {
        pom("<properties><camel.version>4.18.2</camel.version></properties>", "org.apache.camel", "camel-kafka");

        JsonObject answer = tools.camel_migration_check(null, project.toString(), "4.24.0", null, null, true);
        assertThat(answer).containsKeys("notes", "libraries");
        Map<String, Object> libraries = answer.getMap("libraries");
        assertThat(libraries).containsEntry("total", 1).containsEntry("cveError", "not reachable");
    }

    @Test
    void theReleaseThatFixesACve() throws Exception {
        pom("<properties><camel.version>4.18.2</camel.version></properties>", "org.apache.camel", "camel-netty-http");
        vulnerable = true;

        JsonObject answer = tools.camel_cve_check(null, "cve-2026-115689, CVE-1,CVE-2020-1", project.toString(), null, null,
                "4.18.6");
        assertThat(answer.getString("answer")).isEqualTo(
                "CVE-2026-115689 (camel-netty-http): fixed in Camel 4.18.6. Upgrade to 4.18.6, the newest release of"
                                                         + " 4.18. CVE-1 (org.a:client): fixed in Camel 4.18.3. Upgrade to"
                                                         + " 4.18.6, the newest release of 4.18. CVE-2020-1: not a CVE of"
                                                         + " Camel itself, and none of the libraries that the components in"
                                                         + " use bring has it in these releases, so an upgrade of Camel does"
                                                         + " not change it. All of those found are fixed in Camel 4.18.6."
                                                         + " Upgrade to 4.18.6, the newest release of 4.18. Releases checked:"
                                                         + " 4.18.2, 4.18.3, 4.18.4, 4.18.5, 4.18.6. Releases after"
                                                         + " 4.18.6 were not checked. Only these CVEs were"
                                                         + " checked: the releases can have others.");
        // no numbers: a model reads those of some CVEs as all that a release has
        assertThat(answer).containsEntry("from", "4.18.2")
                .containsEntry("releasesChecked", List.of("4.18.2", "4.18.3", "4.18.4", "4.18.5", "4.18.6"))
                .containsKeys("fixed", "notFound").doesNotContainKeys("releases", "left");

        // without a project
        JsonObject same = tools.camel_cve_check(null, "CVE-2026-115689", null, "4.18.2", "netty-http", "4.18.6");
        assertThat(same.getString("answer")).contains("fixed in Camel 4.18.6");
        assertThat((JsonArray) same.get("artifacts")).contains("camel-netty-http");

        assertThat(same.getString("answer")).endsWith("the releases can have others.");

        // which components is not known
        assertThat(tools.camel_cve_check(null, "CVE-1", null, "4.18.2", null, "4.18.6").getString("answer"))
                .contains("Only the core of Camel was checked.");
    }

    @Test
    void theCvesOfEachRelease() throws Exception {
        pom("<properties><camel.version>4.18.2</camel.version></properties>", "org.apache.camel", "camel-netty-http");
        vulnerable = true;

        JsonObject answer = tools.camel_cve_check(null, null, project.toString(), null, null, "4.18.6");

        assertThat(answer).containsKeys("fixed", "left").doesNotContainKeys("answer", "note", "notFound", "releasesChecked");
        List<JsonObject> releases = notes(answer, "releases");
        assertThat(releases.get(0)).doesNotContainKeys("fixed", "fixedBySeverity");
        JsonObject target = releases.get(releases.size() - 1);
        int fixed = target.getInteger("fixed");
        assertThat(fixed).isPositive().isEqualTo(notes(answer, "fixed").size());
        assertThat(target.getMap("fixedBySeverity").values().stream().mapToInt(n -> (Integer) n).sum()).isEqualTo(fixed);
    }

    @Test
    void theReleaseBetweenThoseComparedThatHasTheFix() throws Exception {
        pom("<properties><camel.version>4.18.2</camel.version></properties>", "org.apache.camel", "camel-netty-http");
        vulnerable = true;
        libraryFixedIn = "4.22.1";

        JsonObject answer = tools.camel_cve_check(null, "CVE-1", project.toString(), null, null, "4.22.3");
        assertThat(answer.getString("answer"))
                .startsWith("CVE-1 (org.a:client): fixed in Camel 4.22.1. Upgrade to 4.22.3, the newest")
                .doesNotContain("Not checked");
        assertThat(answer).doesNotContainKey("left");

        // all of them: only the releases that are compared
        answer = tools.camel_cve_check(null, null, project.toString(), null, null, "4.22.3");
        assertThat(answer.getString("note")).startsWith("fixedIn is the first of the releases checked. Not checked, so")
                .contains("4.22.1", "Call this tool with cves");
    }

    @Test
    void theComponentsOfACveCheck() throws Exception {
        vulnerable = true;
        // names of a data format, a language, an artifact and a removed component, and some that Camel does not have
        JsonObject answer = tools.camel_cve_check(null, "CVE-2020-1", null, "4.18.2",
                "netty-http,jacksonXml,jsonpath,camel-main,log4j2 oauth5", "4.18.6");
        assertThat((JsonArray) answer.get("artifacts"))
                .contains("camel-netty-http", "camel-jackson3xml", "camel-jacksonxml",
                        "camel-jsonpath", "camel-main")
                .doesNotContain("camel-log4j2", "camel-oauth5");
        assertThat(answer.getString("answer")).contains("Not a Camel component, so not checked: log4j2, oauth5.")
                .doesNotContain("Only the core");

        assertThat(tools.camel_cve_check(null, "CVE-2020-1", null, "4.18.2", "log4j2", "4.18.6").getString("answer"))
                .contains("none of the libraries that the core of Camel brings has it", "so not checked: log4j2.",
                        "Only the core of Camel was checked.")
                .doesNotContain("components in use bring", "does not change it");

        // the project has its components
        pom("<properties><camel.version>4.18.2</camel.version></properties>", "org.apache.camel", "camel-netty-http");
        answer = tools.camel_cve_check(null, "CVE-2026-115689", project.toString(), null, "kafka", "4.18.6");
        assertThat((JsonArray) answer.get("artifacts")).contains("camel-netty-http").doesNotContain("camel-kafka");
        assertThat(answer.getString("answer")).contains("fixed in Camel 4.18.6")
                .contains("components are those of the project");
        assertThat(tools.camel_cve_check(null, null, project.toString(), null, "kafka", "4.18.6").getString("note"))
                .contains("components are those of the project");
    }

    @Test
    void aReleaseLineIsNotAVersion() {
        // it can be read as its first release or as its newest one
        assertError(() -> tools.camel_cve_check(null, "CVE-2026-115689", null, "4.18", "netty-http", "4.18.6"),
                "camelVersion must be a Camel version of the form x.y.z, was: 4.18. The releases of 4.18 are 4.18.0 to 4.18.");
        assertError(() -> tools.camel_cve_check(null, "CVE-2026-115689", null, "4.18", "netty-http", "4.18.6"),
                "Ask the user which one is in use, do not guess it");
        assertError(() -> tools.camel_migration_check(null, project.toString(), "4.24.0", "4.22", null, null),
                "currentVersion must be a Camel version of the form x.y.z, was: 4.22.");
        assertError(() -> check("4.22", null),
                "targetVersion must be a Camel version of the form x.y.z, was: 4.22. The releases of 4.22 are 4.22.0 to");
    }

    @Test
    void aCveWithoutAVersion() throws Exception {
        JsonObject answer = tools.camel_cve_check(null, "CVE-2026-115689", null, null, null, null);
        assertThat(answer.getString("answer")).startsWith("CVE-2026-115689: of camel-netty-http, fixed in ");
        assertThat(answer.getString("answer")).contains("No project was checked").doesNotContain("guess");
        assertThat(tools.camel_cve_check(null, "CVE-2026-115689,CVE-2020-1", null, null, null, null).getString("answer"))
                .startsWith("This is only a part of the answer. CVE-2026-115689: of camel-netty-http")
                .contains("call this tool again with directory");

        answer = tools.camel_cve_check(null, "CVE-2020-1", null, null, null, null);
        assertThat(answer.getString("answer")).contains("not a CVE of Camel itself");
        assertThat(answer.getString("answer")).contains("call this tool again with directory", "ask the user",
                "Do not guess the version.");
        assertThat(tools.camel_cve_check(null, "CVE-2020-1", null, null, "kafka", null)).isEqualTo(answer);

        // the project does not have it
        pom("", "org.apache.camel", "camel-kafka");
        assertThat(tools.camel_cve_check(null, "CVE-2020-1", project.toString(), null, null, null).getString("answer"))
                .contains("which the project does not have", "camelVersion").doesNotContain("with directory");
        assertError(() -> tools.camel_cve_check(null, null, project.toString(), null, null, null),
                "give the version in use as camelVersion");
        assertError(() -> tools.camel_cve_check(null, null, null, null, "kafka", null),
                "camelVersion is required with components");
        assertError(() -> tools.camel_cve_check(null, null, null, null, null, null), "directory is required");
    }

    @Test
    void passingTestsDoNotRuleOutANote() {
        assertThat(check("4.24.0", null).getString("tests")).startsWith("Passing tests do not show");
        assertThat(check("4.24.0", "camel-kafka").getString("tests")).startsWith("Passing tests do not show");
    }

    @Test
    void theDefaultTargetIsTheNewestKnownRelease() {
        String to = check(null, null).getString("to");

        assertThat(to).matches("4\\.\\d+\\.\\d+").isNotEqualTo("4.18.2");
    }

    @Test
    void aQuarkusProject() throws Exception {
        Files.writeString(repository.resolve("quarkus-camel-bom-3.33.0.pom"),
                "<project>" + managed("org.apache.camel", "camel-direct", "4.18.2", "") + "</project>");
        pom(managed("io.quarkus.platform", "quarkus-camel-bom", "3.33.0", "<type>pom</type><scope>import</scope>"),
                "org.apache.camel.quarkus", "camel-quarkus-kafka");

        JsonObject answer = check("4.24.0", null);

        assertThat(answer).containsEntry("from", "4.18.2").containsEntry("runtime", "quarkus");
        assertThat((JsonArray) answer.get("artifacts")).contains("camel-kafka");
    }

    @Test
    void aNewerReleaseIsReadFromItsCatalog() {
        check("4.99.0", null);

        assertThat(downloaded).containsExactly("4.99.0");
    }

    @Test
    void wrongArguments() throws Exception {
        assertError(() -> tools.camel_migration_check(null, null, null, null, null, null), "directory is required");
        assertError(() -> tools.camel_migration_check(null, "orders", null, null, null, null),
                "must be an absolute path");
        assertError(() -> tools.camel_migration_check(null, project.resolve("none").toString(), null, null, null, null),
                "Not a directory");
        assertError(() -> check("latest", null), "targetVersion must be a Camel version");
        assertError(() -> check("4.14.0", null), "which is newer than 4.14.0");

        pom("", "org.apache.camel", "camel-kafka");
        assertError(() -> check("4.24.0", null), "have no Camel version: give the version in use as currentVersion");
        assertThat(tools.camel_migration_check(null, project.toString(), "4.24.0", "4.22.0", null, null))
                .containsEntry("from", "4.22.0");
    }

    private JsonObject check(String target, String filter) {
        return tools.camel_migration_check(null, project.toString(), target, null, filter, null);
    }

    private static List<JsonObject> notes(JsonObject answer, String key) {
        return ((JsonArray) answer.get(key)).stream().map(JsonObject.class::cast).toList();
    }

    private static void assertError(Runnable call, String message) {
        assertThatThrownBy(call::run).isInstanceOf(ToolCallException.class).hasMessageContaining(message);
    }

    private void pom(String content, String groupId, String artifactId) throws Exception {
        Files.writeString(project.resolve("pom.xml"),
                "<project>" + content + "<dependencies><dependency><groupId>" + groupId + "</groupId><artifactId>"
                                                      + artifactId + "</artifactId></dependency></dependencies></project>");
    }

    private static String managed(String groupId, String artifactId, String version, String more) {
        return "<dependencyManagement><dependencies><dependency><groupId>" + groupId + "</groupId><artifactId>" + artifactId
               + "</artifactId><version>" + version + "</version>" + more
               + "</dependency></dependencies></dependencyManagement>";
    }
}
