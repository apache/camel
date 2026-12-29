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
import java.util.List;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.CamelCommandBaseTestSupport;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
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

    // the Camel version of the CLI
    private String cliVersion = "4.24.0";
    private LocalDate today = LocalDate.of(2026, 12, 29);
    // the versions the catalog was downloaded for
    private final List<String> downloaded = new ArrayList<>();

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

        assertThat(printer.getOutput()).contains("The project already uses Camel 4.24.0").doesNotContain("Notes for");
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
        };
        command.setCamelMain(new CamelJBangMain().withPrinter(printer));
        CommandLineTestHelper.parse(command, args);
        command.projectDir = project;
        return command;
    }
}
