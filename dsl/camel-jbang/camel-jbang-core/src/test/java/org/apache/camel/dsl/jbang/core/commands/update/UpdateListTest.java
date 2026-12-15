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

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.camel.dsl.jbang.core.commands.CamelCommandBaseTestSupport;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.commands.exceptionhandler.CliExecutionExceptionHandler;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.main.download.DownloadException;
import org.apache.camel.main.download.MavenDependencyDownloader;
import org.apache.camel.tooling.maven.MavenArtifact;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.maven.MavenResolutionException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

public class UpdateListTest extends CamelCommandBaseTestSupport {

    @TempDir
    Path repo;

    // the jars of the fake downloader, by artifactId:version
    private final Map<String, Path> artifacts = new HashMap<>();
    // the releases in the maven-metadata.xml of the repositories, by artifact id
    private final Map<String, List<String>> releases = new HashMap<>();
    // the Camel Spring Boot releases and their Spring Boot version
    private final List<String[]> camelSpringBootVersions = new ArrayList<>();
    // why the releases of the recipes cannot be listed, or null
    private DownloadException releasesFailure;
    // whether the Camel Spring Boot releases cannot be listed with their Spring Boot version
    private boolean camelSpringBootFails;
    // the Spring Boot version of the camel-parent pom of a Camel version (from 4.15.0)
    private final Map<String, String> springBootOfCamel = new HashMap<>(Map.of("4.18.5", "3.5.14"));
    // the Spring Boot version of the org.apache.camel.springboot:spring-boot pom of a Camel version (before 4.15.0)
    private final Map<String, String> springBootOfCamelSpringBoot = new HashMap<>();

    @Test
    public void listUpdateVersions() throws Exception {
        UpdateList infraList = new CamelJBangMain().withPrinter(printer).command(new UpdateList());

        infraList.doCall();

        List<String> lines = printer.getLines();
        assertThat(lines.stream().collect(Collectors.joining("\n")))
                .contains("Migrates Camel 4 application to Camel 4.9.0");
    }

    @Test
    public void theLtsReleasesAreListedOnceForEachRuntime() throws Exception {
        ltsReleases();

        assertThat(command("--json").doCall()).isZero();

        JsonArray rows = (JsonArray) Jsoner.deserialize(printer.getStdout());
        List<String> list = rows.stream().map(JsonObject.class::cast)
                .map(r -> r.getString("camelVersion") + " " + r.getString("runtime") + " "
                          + r.getStringOrDefault("runtimeVersion", "") + " " + r.getString("recipesVersion"))
                .map(String::trim)
                .toList();
        assertThat(list).containsExactly(
                "4.24.0 main  4.24.0",
                "4.24.0 spring-boot 4.2.0 4.24.0",
                "4.23.0 main  4.23.0",
                "4.23.0 spring-boot 4.1.0 4.23.0",
                "4.22.3 main  4.24.0",
                "4.22.3 spring-boot 4.1.3 4.24.0",
                // listed with the recipes 4.22.0, not as the LTS release of the recipes 4.22.0 or later
                "4.22.0 main  4.22.0",
                "4.22.0 spring-boot 4.0.0 4.22.0",
                "4.18.6 main  4.24.0",
                "4.18.6 spring-boot 3.5.16 4.24.0",
                "4.18.5 main  4.23.0",
                // not in the list of the Camel Spring Boot releases
                "4.18.5 spring-boot 3.5.14 4.23.0",
                // no Spring Boot recipe for the 4.10 LTS line
                "4.10.6 main  4.24.0");
        assertThat(rows.stream().map(JsonObject.class::cast)
                .filter(r -> "4.18.6".equals(r.getString("camelVersion")) && "spring-boot".equals(r.getString("runtime")))
                .map(r -> r.getString("description")))
                .containsExactly("Migrates Camel Spring Boot 4 application to Camel Spring Boot 4.18.6 LTS"
                                 + " (with the recipes 4.24.0)");
    }

    @Test
    public void aReleaseOfTheRecipesThatCannotBeRead() throws Exception {
        ltsReleases();
        artifacts.remove("camel-upgrade-recipes:4.23.0");

        assertThat(command("--json").doCall()).isZero();

        JsonArray rows = (JsonArray) Jsoner.deserialize(printer.getStdout());
        assertThat(rows.stream().map(JsonObject.class::cast).map(r -> r.getString("camelVersion")))
                .contains("4.23.0", "4.18.6")
                .doesNotContain("4.18.5");
        assertThat(printer.getStderr())
                .contains("Some LTS releases may be missing, as some releases of the Camel upgrade recipes cannot be"
                          + " read: cannot download org.apache.camel.upgrade:camel-upgrade-recipes:4.23.0");
    }

    @Test
    public void theSpringBootVersionOfAReleaseNotInTheListOfCamelSpringBoot() throws Exception {
        ltsReleases();
        // such as a release of the recipes in Maven Central, while the Camel Spring Boot versions come from --repos
        release("camel-upgrade-recipes", "4.25.0", Map.of());
        release("camel-spring-boot-upgrade-recipes", "4.25.0", null);
        springBootOfCamel.put("4.25.0", "4.2.1");

        assertThat(command("--json").doCall()).isZero();

        JsonArray rows = (JsonArray) Jsoner.deserialize(printer.getStdout());
        assertThat(rows.stream().map(JsonObject.class::cast)
                .filter(r -> "4.25.0".equals(r.getString("camelVersion")) && "spring-boot".equals(r.getString("runtime")))
                .map(r -> r.getString("runtimeVersion")))
                .containsExactly("4.2.1");
    }

    @Test
    public void theSpringBootVersionOfTheReleaseBeforeTheOneOfItsMinorRelease() throws Exception {
        ltsReleases();
        release("camel-upgrade-recipes", "4.25.0", Map.of());
        release("camel-spring-boot-upgrade-recipes", "4.25.0", null);
        // a later patch release of Camel Spring Boot, with another Spring Boot version
        camelSpringBootVersions.add(new String[] { "4.25.1", "4.2.2" });
        springBootOfCamel.put("4.25.0", "4.2.1");
        // before 4.15.0, the Camel Spring Boot pom declares the Spring Boot version
        release("camel-upgrade-recipes", "4.14.0", Map.of());
        release("camel-spring-boot-upgrade-recipes", "4.14.0", null);
        springBootOfCamelSpringBoot.put("4.14.0", "3.5.3");
        // the Camel Spring Boot releases before 4.15.0 are listed without their Spring Boot version
        camelSpringBootVersions.add(new String[] { "4.14.0", null });
        // a release of the recipes only, which the Camel Spring Boot release of its minor release fits
        release("camel-upgrade-recipes", "4.14.0.1", Map.of());
        release("camel-spring-boot-upgrade-recipes", "4.14.0.1", null);
        // also when the Camel Spring Boot releases of the minor release are not listed, such as with --repo
        release("camel-upgrade-recipes", "4.12.1", Map.of());
        release("camel-spring-boot-upgrade-recipes", "4.12.1", null);
        springBootOfCamelSpringBoot.put("4.12.0", "3.5.0");

        assertThat(command("--json").doCall()).isZero();

        JsonArray rows = (JsonArray) Jsoner.deserialize(printer.getStdout());
        assertThat(rows.stream().map(JsonObject.class::cast)
                .filter(r -> "spring-boot".equals(r.getString("runtime"))
                        && List.of("4.25.0", "4.14.0.1", "4.14.0", "4.12.1").contains(r.getString("camelVersion")))
                .map(r -> r.getString("camelVersion") + " " + r.getString("runtimeVersion")))
                .containsExactly("4.25.0 4.2.1", "4.14.0.1 3.5.3", "4.14.0 3.5.3", "4.12.1 3.5.0");
    }

    @Test
    public void theSpringBootVersionOfAReleaseOfTheRecipesOnlyIsTheOneOfTheFirstReleaseOfItsMinorRelease() throws Exception {
        release("camel-upgrade-recipes", "4.14.0.1", Map.of());
        release("camel-spring-boot-upgrade-recipes", "4.14.0.1", null);
        springBootOfCamelSpringBoot.put("4.14.0", "3.5.4");
        // a later patch release, the only one that a repository lists, such as with --repo
        camelSpringBootVersions.add(new String[] { "4.14.9", null });
        springBootOfCamelSpringBoot.put("4.14.9", "3.5.16");

        assertThat(command("--json").doCall()).isZero();

        JsonArray rows = (JsonArray) Jsoner.deserialize(printer.getStdout());
        assertThat(rows.stream().map(JsonObject.class::cast)
                .filter(r -> "spring-boot".equals(r.getString("runtime")))
                .map(r -> r.getString("camelVersion") + " " + r.getString("runtimeVersion")))
                .containsExactly("4.14.0.1 3.5.4");
    }

    @Test
    public void theReleasesCannotBeListed() throws Exception {
        // every metadata lookup fails: the failure lists the repositories, without marking the ones that cannot be
        // reached, and the message has their URLs
        MavenResolutionException cause = new MavenResolutionException("Could not transfer metadata");
        cause.getRepositories().add("https://repo1.maven.org/maven2");
        cause.getRepositories().add("https://user:secret@repo.example.com:8443/secret-token/maven2?token=secret");
        releasesFailure = new DownloadException(
                "Cannot resolve available versions in " + String.join(", ", cause.getRepositories()), cause);
        UpdateList command = command("--json");

        Throwable failure = catchThrowable(command::doCall);

        // a failure without the exception, whose message has the repository URLs
        assertThat(failure).isInstanceOf(CliException.class).hasNoCause()
                .hasMessage("Cannot list the releases of the Camel upgrade recipes (the releases cannot be listed from"
                            + " these Maven repositories: https://repo1.maven.org, https://repo.example.com:8443)");
        // with --json, an error document on stdout
        assertThat(new CliExecutionExceptionHandler(new CamelJBangMain().withPrinter(printer)).handle(failure, command))
                .isEqualTo(CliExitCode.FAILURE);
        JsonObject error = (JsonObject) Jsoner.deserialize(printer.getStdout().strip());
        assertThat(error.getString("status")).isEqualTo("error");
        assertThat(error.getString("message")).startsWith("Cannot list the releases").doesNotContain("secret");
        assertThat(printer.getStderr()).doesNotContain("secret");
    }

    @Test
    public void theSpringBootVersionsWhenTheCamelSpringBootReleasesCannotBeListed() throws Exception {
        ltsReleases();
        camelSpringBootFails = true;
        springBootOfCamel.put("4.24.0", "4.2.0");

        assertThat(command("--json").doCall()).isZero();

        JsonArray rows = (JsonArray) Jsoner.deserialize(printer.getStdout());
        assertThat(rows.stream().map(JsonObject.class::cast)
                .filter(r -> "spring-boot".equals(r.getString("runtime")) && "4.24.0".equals(r.getString("camelVersion")))
                .map(r -> r.getString("runtimeVersion")))
                .containsExactly("4.2.0");
    }

    @Test
    public void theLtsReleasesInTheTable() throws Exception {
        ltsReleases();

        assertThat(command().doCall()).isZero();

        assertThat(printer.getOutput())
                .contains("Migrates Camel 4 application to Camel 4.18.6 LTS (with the recipes 4.24.0)")
                .contains("Migrates Camel 4 application to Camel 4.10.6 LTS (with the recipes 4.24.0)")
                .doesNotContain("Camel Spring Boot 4.10.6");
    }

    private UpdateList command(String... args) {
        UpdateList command = new UpdateList() {
            @Override
            protected MavenDependencyDownloader createDownloader() {
                return downloader();
            }

            @Override
            protected int terminalWidth() {
                // wide enough for the descriptions, whatever the terminal of the build
                return 250;
            }
        };
        command.setCamelMain(new CamelJBangMain().withPrinter(printer));
        CommandLineTestHelper.parse(command, args);
        return command;
    }

    // a downloader with the recipes and versions of the test, and nothing else
    private MavenDependencyDownloader downloader() {
        return new MavenDependencyDownloader() {
            @Override
            public MavenArtifact downloadArtifact(String groupId, String artifactId, String version) {
                String springBoot = "org.apache.camel:camel-parent:pom".equals(groupId + ":" + artifactId)
                        ? springBootOfCamel.get(version)
                        : "org.apache.camel.springboot:spring-boot:pom".equals(groupId + ":" + artifactId)
                                ? springBootOfCamelSpringBoot.get(version)
                        : null;
                if (springBoot != null) {
                    return new MavenArtifact(
                            MavenGav.parseGav(groupId + ":" + artifactId + ":" + version), pom(version, springBoot));
                }
                Path jar = artifacts.get(artifactId + ":" + version);
                if (jar == null) {
                    throw new DownloadException("Cannot resolve dependencies in https://repo1.maven.org/maven2");
                }
                return new MavenArtifact(MavenGav.parseGav(groupId + ":" + artifactId + ":" + version), jar.toFile());
            }

            @Override
            public List<String[]> resolveAvailableVersions(
                    String groupId, String artifactId, String minimumVersion, String repo) {
                if ("camel-spring-boot".equals(artifactId)) {
                    if (camelSpringBootFails) {
                        throw new DownloadException("Cannot resolve dependencies in https://repo1.maven.org/maven2");
                    }
                    return camelSpringBootVersions;
                }
                // the releases of the recipes come from all the repositories, as camel update run looks them up
                assertThat(artifactId).doesNotContain("upgrade-recipes");
                return List.of();
            }

            @Override
            public List<String> resolveAvailableVersions(String groupId, String artifactId, boolean fresh) {
                if (releasesFailure != null) {
                    throw releasesFailure;
                }
                return releases.getOrDefault(artifactId, List.of());
            }

            @Override
            protected void doBuild() {
            }

            @Override
            protected void doInit() {
            }

            @Override
            protected void doStart() {
            }

            @Override
            protected void doStop() {
            }
        };
    }

    // a pom that declares the Spring Boot version, as camel-parent does
    private File pom(String version, String springBootVersion) {
        try {
            Path pom = repo.resolve("pom-" + version + "-" + springBootVersion + ".xml");
            Files.writeString(pom, """
                    <project>
                      <modelVersion>4.0.0</modelVersion>
                      <groupId>org.apache.camel</groupId><artifactId>parent</artifactId><version>%s</version>
                      <properties><spring-boot-version>%s</spring-boot-version></properties>
                    </project>
                    """.formatted(version, springBootVersion));
            return pom.toFile();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void release(String artifactId, String version, Map<String, String> versionsProperties, String... files)
            throws Exception {
        artifacts.put(artifactId + ":" + version,
                RecipesJars.write(repo.resolve(artifactId + "-" + version + ".jar"), versionsProperties, files));
        List<String> list = new ArrayList<>(releases.getOrDefault(artifactId, List.of()));
        list.add(version);
        releases.put(artifactId, list);
    }

    private void ltsReleases() throws Exception {
        release("camel-upgrade-recipes", "4.22.0",
                Map.of("camel4.10.lts.version", "4.10.6", "camel4.18.lts.version", "4.18.3"),
                "4.10LTS.yaml", "org.apache.camel.upgrade.Camel410LTSMigrationRecipe",
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
        release("camel-upgrade-recipes", "4.24.0",
                Map.of("camel4.10.lts.version", "4.10.6", "camel4.18.lts.version", "4.18.6",
                        "camel4.22.lts.version", "4.22.3"),
                "4.10LTS.yaml", "org.apache.camel.upgrade.Camel410LTSMigrationRecipe",
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe",
                "4.22LTS.yaml", "org.apache.camel.upgrade.Camel422LTSMigrationRecipe");
        release("camel-upgrade-recipes", "4.23.0",
                Map.of("camel4.10.lts.version", "4.10.6", "camel4.18.lts.version", "4.18.5"),
                "4.10LTS.yaml", "org.apache.camel.upgrade.Camel410LTSMigrationRecipe",
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
        release("camel-spring-boot-upgrade-recipes", "4.22.0", null,
                "4.18LTS.yaml", "org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe");
        release("camel-spring-boot-upgrade-recipes", "4.23.0", null,
                "4.18LTS.yaml", "org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe");
        release("camel-spring-boot-upgrade-recipes", "4.24.0", null,
                "4.18LTS.yaml", "org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe",
                "4.22LTS.yaml", "org.apache.camel.upgrade.CamelSpringBoot422LTSMigrationRecipe");
        camelSpringBootVersions.add(new String[] { "4.18.6", "3.5.16" });
        camelSpringBootVersions.add(new String[] { "4.22.0", "4.0.0" });
        camelSpringBootVersions.add(new String[] { "4.22.3", "4.1.3" });
        camelSpringBootVersions.add(new String[] { "4.23.0", "4.1.0" });
        camelSpringBootVersions.add(new String[] { "4.24.0", "4.2.0" });
    }
}
