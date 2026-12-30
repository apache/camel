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

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.CamelCommandBaseTestSupport;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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

    private JsonObject json(String version) throws Exception {
        printer = new StringPrinter();
        command(version, "--json").doCall();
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
