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

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.catalog.cve.Dependency;
import org.apache.camel.catalog.cve.OsvClient;
import org.apache.camel.catalog.cve.VulnerabilitySource;
import org.apache.camel.dsl.jbang.core.commands.CamelCommandBaseTestSupport;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.tooling.maven.MavenDownloader;
import org.apache.camel.tooling.maven.MavenDownloaderImpl;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * camel update check: with the releases, advisories and upgrade guides of the catalog, and nothing downloaded.
 */
class UpdateCheckTest extends CamelCommandBaseTestSupport {

    @TempDir
    Path project;

    @TempDir
    Path repositoryDir;

    // the Camel version of the CLI
    private String cliVersion = "4.24.0";
    private LocalDate today = LocalDate.of(2026, 12, 29);
    // the versions the catalog was downloaded for
    private final List<String> downloaded = new ArrayList<>();
    // the poms of the Maven repositories, and those that were looked up
    private final Map<String, Path> repository = new HashMap<>();
    private final List<String> lookups = new ArrayList<>();

    @Test
    void projectWithAPom() throws Exception {
        pom("4.18.2", "camel-kafka", "camel-irc");

        assertThat(command("4.24.0").doCall()).isEqualTo(CliExitCode.OK);

        assertThat(printer.getOutput())
                .contains("Camel 4.18.2 LTS, end of life 2027-02-16 · newer on this line: 4.18.")
                .contains("Update from 4.18.2 (")
                .contains("Camel 4.24.0 needs Java 21 or newer (Camel 4.18.2: Java 17)")
                .contains("Uses: camel-irc, camel-kafka")
                .contains("camel-irc was removed in 4.23")
                .containsPattern("Notes for what the project uses \\(\\d+ breaking")
                .contains("camel-irc - removed")
                .containsPattern("\\d+ more that are not breaking: list them with --all")
                .contains("notes about components that were not found in the project are left out");
        assertThat(printer.getStderr()).contains("camel update run 4.24.0 --dry-run");
        assertThat(downloaded).isEmpty();
    }

    @Test
    void theDefaultIsTheVersionOfTheCli() throws Exception {
        pom("4.18.2", "camel-kafka");

        assertThat(command().doCall()).isEqualTo(CliExitCode.OK);

        assertThat(printer.getOutput()).contains(") to 4.24.0");
    }

    @Test
    void aSnapshotCliNeedsTheVersion() throws Exception {
        pom("4.18.2", "camel-kafka");
        cliVersion = "4.25.0-SNAPSHOT";

        assertUsage(command(), "This Camel CLI is 4.25.0-SNAPSHOT, not a release");
        // the release this build becomes: its catalog has the changes
        assertThat(command("4.25.0").doCall()).isEqualTo(CliExitCode.OK);
        assertThat(downloaded).isEmpty();
    }

    @Test
    void aLineIsItsNewestRelease() throws Exception {
        pom("4.18.2", "camel-kafka");

        JsonObject doc = json("4.22");

        assertThat(doc.getString("to")).startsWith("4.22.").isNotEqualTo("4.22.0");
    }

    @Test
    void aNewerReleaseThanTheCliIsReadFromItsCatalog() throws Exception {
        pom("4.18.2", "camel-kafka");

        assertThat(command("4.99.0").doCall()).isEqualTo(CliExitCode.OK);

        assertThat(downloaded).containsExactly("4.99.0");
    }

    @Test
    void theProjectIsNotDowngraded() throws Exception {
        pom("4.24.0", "camel-kafka");

        assertThatThrownBy(() -> command("4.22.3").doCall()).isInstanceOf(CliException.class)
                .hasMessageContaining("which is newer than 4.22.3");
    }

    @Test
    void theProjectAlreadyUsesTheVersion() throws Exception {
        pom("4.24.0", "camel-kafka");

        assertThat(command("4.24.0").doCall()).isEqualTo(CliExitCode.OK);

        assertThat(printer.getOutput()).contains("The project already uses Camel 4.24.0").doesNotContain("Notes for")
                .contains("Then give the version before it with --from").doesNotContain("Passing tests");
        assertThat(printer.getStderr()).doesNotContain("camel update run");
    }

    @Test
    void springBoot() throws Exception {
        pom("4.18.2", "org.apache.camel.springboot", "camel-kafka-starter");

        command("4.22.3").doCall();

        assertThat(printer.getOutput()).contains("Uses: camel-kafka");
        assertThat(printer.getStderr()).contains("camel update run 4.22.3 --runtime=spring-boot --dry-run");
    }

    @Test
    void aFolderWithoutAPom() throws Exception {
        Files.writeString(project.resolve("orders.camel.yaml"), """
                - from:
                    uri: kafka:orders
                    steps:
                      - log: hello
                """);

        assertUsage(command("4.22.3"), "give it with --from");

        assertThat(command("4.22.3", "--from=4.18.2").doCall()).isEqualTo(CliExitCode.OK);
        assertThat(printer.getOutput()).contains("Update from 4.18.2 (--from) to 4.22.3").contains("camel-kafka");
        assertThat(printer.getStderr()).doesNotContain("camel update run");

        Files.writeString(project.resolve("application.properties"), "camel.jbang.camel-version=4.18.3\n");
        assertThat(json("4.22.3")).containsEntry("from", "4.18.3")
                .containsEntry("versionFrom", "camel.jbang.camel-version in application.properties");
    }

    @Test
    void allAndDetails() throws Exception {
        pom("4.18.2", "camel-kafka");

        command("4.22.3", "--all", "--details").doCall();

        assertThat(printer.getOutput()).doesNotContain("with --all")
                .contains("## camel-kafka").contains("https://camel.apache.org/manual/camel-4x-upgrade-guide-4_");
    }

    @Test
    void jsonDocument() throws Exception {
        pom("4.18.2", "camel-kafka");

        JsonObject doc = json("4.22.3");

        assertThat(doc).containsEntry("from", "4.18.2").containsEntry("to", "4.22.3").containsEntry("failed", false);
        assertThat((JsonArray) doc.get("artifacts")).containsExactly("camel-kafka");
        assertThat((JsonArray) doc.get("notes")).isNotEmpty();
        assertThat(doc.getString("hint")).startsWith("Passing tests do not show that a note does not apply");
    }

    @ParameterizedTest
    @CsvSource({ "none,2030-01-01,0", "eol,2026-12-29,0", "eol,2030-01-01,1", "any,2030-01-01,1", "ANY,2030-01-01,1" })
    void failOnEndOfLife(String failOn, String date, int exitCode) throws Exception {
        pom("4.18.2", "camel-kafka");
        today = LocalDate.parse(date);

        assertThat(command("4.22.3", "--fail-on=" + failOn).doCall()).isEqualTo(exitCode);
    }

    @Test
    void failOnSecurity() throws Exception {
        // CVE-2025-27636 is about the header filter of Camel itself
        pom("4.10.1", "camel-kafka");

        assertThat(command("4.22.3", "--fail-on=security").doCall()).isEqualTo(CliExitCode.FAILURE);

        assertThat(printer.getOutput()).contains("Security advisories of Camel 4.10.1 (").contains("CVE-");
    }

    @Test
    void wrongOptions() throws Exception {
        pom("4.18.2", "camel-kafka");

        assertUsage(command("4.22.3", "--fail-on=high"), "--fail-on must be one of security, eol, any, none");
        assertUsage(command("LATEST"), "must be a Camel version");
    }

    @Test
    void quarkusProjectHasTheVersionOfItsPlatform() throws Exception {
        repository("io.quarkus.platform:quarkus-camel-bom:3.33.0", managed("org.apache.camel", "camel-direct", "4.18.2", ""));
        projectPom("""
                <properties><platform>3.33.0</platform></properties>
                """ + managed("io.quarkus.platform", "quarkus-bom", "${platform}", IMPORT)
                .replace("</dependencies></dependencyManagement>",
                        dependency("io.quarkus.platform", "quarkus-camel-bom", "${platform}", IMPORT)
                                                                   + "</dependencies></dependencyManagement>")
                   + "<dependencies>" + dependency("org.apache.camel.quarkus", "camel-quarkus-kafka", null, "")
                   + "</dependencies>");

        assertThat(command("4.24.0").doCall()).isEqualTo(CliExitCode.OK);

        assertThat(printer.getOutput())
                .contains("Update from 4.18.2 (Camel in io.quarkus.platform:quarkus-camel-bom:3.33.0) to 4.24.0")
                .contains("Uses: camel-kafka");
        assertThat(printer.getStderr()).contains("camel update run 4.24.0 --runtime=quarkus --dry-run");
        // the large BOM of Quarkus itself is not needed
        assertThat(lookups).containsExactly("io.quarkus.platform:quarkus-camel-bom:3.33.0");
    }

    @Test
    void aParentOutsideOfTheProject() throws Exception {
        repository("com.acme:base:7", "<properties><camel.version>4.18.2</camel.version></properties>");
        repository("com.acme:parent:1.0", "<parent><groupId>com.acme</groupId><artifactId>base</artifactId>"
                                          + "<version>7</version></parent><dependencies>"
                                          + dependency("org.apache.camel", "camel-ftp", null, "") + "</dependencies>");
        projectPom("<parent><groupId>com.acme</groupId><artifactId>parent</artifactId><version>1.0</version></parent>"
                   + "<dependencies>" + dependency("org.apache.camel", "camel-kafka", null, "") + "</dependencies>");

        assertThat(command("4.24.0").doCall()).isEqualTo(CliExitCode.OK);

        assertThat(printer.getOutput()).contains("Update from 4.18.2 (property camel.version in com.acme:base:7) to 4.24.0")
                .contains("Uses: camel-ftp, camel-kafka");
    }

    @Test
    void aBomThatImportsTheCamelBom() throws Exception {
        repository("com.acme:bom:2", managed("com.acme", "camel-stack", "3", IMPORT));
        repository("com.acme:camel-stack:3", "<properties><cv>4.18.2</cv></properties>"
                                             + managed("org.apache.camel", "camel-bom", "${cv}", IMPORT));
        projectPom(managed("com.acme", "bom", "2", IMPORT));

        assertThat(command("4.24.0").doCall()).isEqualTo(CliExitCode.OK);

        assertThat(printer.getOutput()).contains("Update from 4.18.2 (Camel in com.acme:camel-stack:3) to 4.24.0");
    }

    @Test
    void theRepositoriesAreNotUsedWhenTheProjectHasTheVersion() throws Exception {
        projectPom("<parent><groupId>com.acme</groupId><artifactId>parent</artifactId><version>1.0</version></parent>"
                   + "<properties><camel.version>4.18.2</camel.version></properties>"
                   + managed("com.acme", "bom", "2", IMPORT));

        assertThat(command("4.24.0").doCall()).isEqualTo(CliExitCode.OK);

        assertThat(lookups).isEmpty();
    }

    @Test
    void aVersionThatIsNotFoundAnywhere() throws Exception {
        projectPom("<parent><groupId>com.acme</groupId><artifactId>parent</artifactId><version>1.0</version></parent>"
                   + managed("com.acme", "bom", "2", IMPORT));

        assertUsage(command("4.24.0"), "Cannot find a Camel version in the pom.xml, its parents and the BOMs it imports");
        assertThat(lookups).containsExactly("com.acme:parent:1.0", "com.acme:bom:2");
    }

    @Test
    void theLibrariesOfCamel() throws Exception {
        projectPom("<parent><groupId>com.acme</groupId><artifactId>parent</artifactId><version>1.0</version></parent>"
                   + "<properties><camel.version>4.18.2</camel.version></properties>"
                   + managed("com.acme", "bom", "2", IMPORT) + "<dependencies>"
                   + dependency("org.apache.camel", "camel-kafka", null, "") + dependency("org.p", "pinned", "1.0", "")
                   + "</dependencies>");

        assertThat(command("4.24.0", "--libraries").doCall()).isEqualTo(CliExitCode.OK);

        assertThat(printer.getOutput()).contains("Libraries that Camel brings")
                .contains("1 in 4.24.0, 1 with another version than in 4.18.2, with a major step:")
                .containsPattern("org.a:client +3.9.2 +4.4.0")
                .contains("1 fixed by the update (1 high), 0 in 4.24.0")
                .contains("Left out, as the project gives them a version: org.p:pinned")
                .contains("from com.acme:parent, com.acme:bom: camel dependency audit checks those it uses");
        Map<String, Object> libraries = json("4.24.0", "--libraries").getMap("libraries");
        assertThat(libraries).containsKeys("total", "changed", "majorSteps", "cves");
        // only when asked for
        assertThat(json("4.24.0")).doesNotContainKey("libraries");
    }

    @Test
    void onlyTheVulnerabilities() throws Exception {
        pom("4.18.2", "camel-kafka");

        assertThat(command("4.24.0", "--cves").doCall()).isEqualTo(CliExitCode.OK);

        assertThat(printer.getOutput()).contains("Known vulnerabilities from Camel 4.18.2 (")
                .containsPattern("RELEASE +CVES +CAMEL +LIBRARIES").containsPattern("4.18.3 +\\d+")
                .containsPattern("4.22.3 +\\d+")
                .containsPattern("HIGH +CVE-1 +org.a:client +4.18.3").doesNotContain("Notes for", "The first release");

        printer = new StringPrinter();
        assertThat(command("4.24.0", "--cve-id=CVE-1,CVE-2020-1").doCall()).isEqualTo(CliExitCode.OK);
        assertThat(printer.getOutput()).contains("The first release that fixes all of those found: 4.18.3")
                .contains("CVE-2020-1: not in these releases for the components in use");

        JsonObject doc = json("4.24.0", "--cve-id=CVE-1,CVE-2020-1");
        assertThat(doc).containsEntry("from", "4.18.2").containsEntry("to", "4.24.0").doesNotContainKey("notes");
        Map<String, Object> cves = doc.getMap("cves");
        assertThat(cves).hasEntrySatisfying("notFound", v -> assertThat(v).asString().contains("CVE-2020-1"));
        assertThat((JsonArray) cves.get("fixed")).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = { "--cves", "--libraries" })
    void springBootHasItsOwnVersions(String option) throws Exception {
        pom("4.18.2", "org.apache.camel.springboot", "camel-kafka-starter");

        assertThat(command("4.24.0", option).doCall()).isEqualTo(CliExitCode.OK);

        assertThat(printer.getOutput()).contains("Spring Boot gives many libraries a version of its own")
                .contains("camel dependency audit");
    }

    @Test
    void theLibrariesNeedTheMavenRepositories() throws Exception {
        pom("4.18.2", "camel-kafka");

        assertUsage(command("4.24.0", "--cves", "--download=false"), "--cves reads the Maven repositories");
        assertUsage(command("4.24.0", "--libraries", "--download=false"), "--libraries reads the Maven repositories");
    }

    private static final String IMPORT = "<type>pom</type><scope>import</scope>";

    private void projectPom(String content) throws Exception {
        Files.writeString(project.resolve("pom.xml"), "<project>" + content + "</project>");
    }

    private void repository(String gav, String content) throws Exception {
        String[] parts = gav.split(":");
        Path file = Files.createDirectories(repositoryDir.resolve(parts[1])).resolve("the.pom");
        Files.writeString(file, "<project><groupId>" + parts[0] + "</groupId><artifactId>" + parts[1]
                                + "</artifactId><version>" + parts[2] + "</version>" + content + "</project>");
        repository.put(gav, file);
    }

    private static String managed(String groupId, String artifactId, String version, String more) {
        return "<dependencyManagement><dependencies>" + dependency(groupId, artifactId, version, more)
               + "</dependencies></dependencyManagement>";
    }

    private static String dependency(String groupId, String artifactId, String version, String more) {
        return "<dependency><groupId>" + groupId + "</groupId><artifactId>" + artifactId + "</artifactId>"
               + (version != null ? "<version>" + version + "</version>" : "") + more + "</dependency>";
    }

    private void assertUsage(UpdateCheck command, String message) {
        assertThatThrownBy(command::doCall).isInstanceOfSatisfying(CliException.class,
                e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.USAGE)).hasMessageContaining(message);
    }

    private JsonObject json(String... args) throws Exception {
        printer = new StringPrinter();
        List<String> all = new ArrayList<>(List.of(args));
        all.add("--json");
        command(all.toArray(String[]::new)).doCall();
        return (JsonObject) Jsoner.deserialize(printer.getOutput());
    }

    private void pom(String version, String... artifacts) throws Exception {
        String group = artifacts[0].startsWith("org.") ? artifacts[0] : "org.apache.camel";
        StringBuilder sb = new StringBuilder(
                "<project><properties><camel.version>" + version
                                             + "</camel.version></properties><dependencies>");
        for (String a : artifacts) {
            if (!a.equals(group)) {
                sb.append("<dependency><groupId>").append(group).append("</groupId><artifactId>").append(a)
                        .append("</artifactId></dependency>");
            }
        }
        Files.writeString(project.resolve("pom.xml"), sb.append("</dependencies></project>").toString());
    }

    private UpdateCheck command(String... args) {
        UpdateCheck command = new UpdateCheck() {
            @Override
            protected String cliCamelVersion() {
                return cliVersion;
            }

            @Override
            protected LocalDate today() {
                return today;
            }

            @Override
            protected CamelCatalog loadCatalog(String version) {
                downloaded.add(version);
                return new DefaultCamelCatalog(true);
            }

            @Override
            protected MavenDownloader downloader() {
                return new MavenDownloaderImpl() {
                    @Override
                    public List<MavenGav> collectArtifacts(List<String> gavs, Set<String> repos, boolean snapshots) {
                        String version = MavenGav.parseGav(gavs.get(0)).getVersion();
                        return Stream.of("org.apache.camel:camel-api:" + version, "org.p:pinned:" + version,
                                "org.a:client:" + ("4.24.0".equals(version)
                                        ? "4.4.0" : "4.18.2".equals(version) ? "3.9.2" : "3.9.3"))
                                .map(MavenGav::parseGav).toList();
                    }
                };
            }

            @Override
            protected VulnerabilitySource vulnerabilities() {
                return new VulnerabilitySource() {
                    @Override
                    public Map<String, List<OsvClient.Vulnerability>> queryBatch(List<Dependency> entries) {
                        String old = "org.a:client:3.9.2";
                        return entries.stream().noneMatch(d -> old.equals(d.gav()))
                                ? Map.of()
                                : Map.of(old, List.of(new OsvClient.Vulnerability(
                                        "GHSA-1", "About CVE-1", null, "HIGH", null, null, List.of("CVE-1"), List.of())));
                    }

                    @Override
                    public String lastError() {
                        return null;
                    }
                };
            }

            @Override
            protected Path pom(MavenGav gav) {
                String name = gav.getGroupId() + ":" + gav.getArtifactId() + ":" + gav.getVersion();
                lookups.add(name);
                return repository.get(name);
            }
        };
        command.setCamelMain(new CamelJBangMain().withPrinter(printer));
        CommandLineTestHelper.parse(command, args);
        command.projectDir = project;
        return command;
    }
}
