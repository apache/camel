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

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;

import org.apache.camel.dsl.jbang.core.commands.CamelCommandBaseTestSupport;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.main.download.DownloadException;
import org.apache.camel.main.download.MavenDependencyDownloader;
import org.apache.camel.tooling.maven.DefaultRepositoryResolver;
import org.apache.camel.tooling.maven.MavenArtifact;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.maven.MavenResolutionException;
import org.apache.camel.tooling.maven.RepositoryResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * camel update run: the Maven command that updates a project with the Camel upgrade recipes (Camel Main and Spring
 * Boot) or the Quarkus Maven plugin (Quarkus). The command is not run, and nothing is downloaded.
 */
class UpdateRunTest extends CamelCommandBaseTestSupport {

    @TempDir
    Path project;

    @TempDir
    Path repo;

    // what the fake downloader has, by artifact id and version (artifactId:version), or by artifact id for any version
    private final Map<String, Path> artifacts = new HashMap<>();
    // what the update downloaded: artifact id and version
    private final List<String> downloaded = new ArrayList<>();
    // the versions the fake downloader resolves the requested versions to, as a real downloader
    private final Map<String, String> resolvedVersions = new HashMap<>();
    // the artifact id and version the fake downloader cannot resolve, as a real downloader
    private String unresolvable;
    // the releases in the maven-metadata.xml of Maven Central, by artifact id, in the order of the metadata
    private final Map<String, List<String>> releases = new HashMap<>();
    // the releases in the maven-metadata.xml of the other repositories, by repository and artifact id
    private final Map<String, Map<String, List<String>>> repositoryReleases = new HashMap<>();
    // why the releases cannot be listed (such as unreachable repositories), or null
    private DownloadException releasesFailure;
    // whether a missing artifact fails as with the real downloader, instead of null
    private boolean missingFails;
    // whether a repository (with credentials in its URL) cannot be reached, as the downloader of main reports it: the
    // downloader of this branch does not say which repositories cannot be reached
    private boolean unreachable;
    // the repositories the releases cannot be listed from
    private final Set<String> failingRepositories = new HashSet<>();
    // whether the releases were listed with fresh metadata
    private Boolean freshReleases;
    // how many times the releases were listed
    private int releaseLookups;
    // whether the downloader downloads, once the command uses it
    private Boolean download;
    // the versions of the Camel Quarkus catalog: the Camel version and the Camel Quarkus version
    private final List<String[]> quarkusVersions = new ArrayList<>();
    // whether the Camel Quarkus versions are looked up with fresh metadata
    private Boolean quarkusFresh;
    // the Camel version of the CLI
    private String cliVersion = "4.25.0-SNAPSHOT";
    // the command the update ran
    private List<String> command;

    @BeforeEach
    void pom() throws Exception {
        Files.writeString(project.resolve("pom.xml"), "<project/>");
    }

    @Test
    void withoutAMavenProjectIsAFailure() throws Exception {
        Files.delete(project.resolve("pom.xml"));

        assertThat(command("4.18.0").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains("No Maven Project found in the current directory");
        assertThat(command).isNull();
    }

    @Test
    void camelMainRunsTheRewritePluginWithTheLatestRecipe() throws Exception {
        recipes("camel-upgrade-recipes", "4.25.0", "6.47.0", "4.4.yaml",
                "org.apache.camel.upgrade.camel44.CamelMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command("4.25.0").doCall()).isZero();

        assertThat(command).contains("--no-transfer-progress",
                "org.openrewrite.maven:rewrite-maven-plugin:6.47.0:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.25.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelMigrationRecipe");
    }

    @Test
    void theRecipesAreResolvedBeforeTheCommand() throws Exception {
        Path jar = recipes("camel-upgrade-recipes", "4.25.0", "6.47.0", "4.4.yaml",
                "org.apache.camel.upgrade.camel44.CamelMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");
        UpdateRun command = command("4.25.0", "--extraActiveRecipes=org.example.MyRecipe",
                "--extraRecipeArtifactCoordinates=org.example:recipes:1.0");

        ResolvedRecipes resolved = new CamelUpdate(command.updateMixin, downloader()).resolve();

        assertThat(resolved.version()).isEqualTo("4.25.0");
        assertThat(resolved.recipeArtifactCoordinates()).isEqualTo("org.apache.camel.upgrade:camel-upgrade-recipes:4.25.0");
        assertThat(resolved.recipeJar()).isEqualTo(jar);
        assertThat(resolved.activeRecipes()).containsExactly("org.apache.camel.upgrade.CamelMigrationRecipe");
        assertThat(resolved.rewriteMavenPluginVersion()).isEqualTo("6.47.0");
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource({
            "4.8.0, 6.0.4", "4.9.0, 6.0.4", "4.14.0.1, 6.0.4", "4.17.0, 6.0.4", "4.18.0, 6.46.1", "4.22.0, 6.46.1",
            "4.24.0, 6.46.1", "4.24.0-SNAPSHOT, 6.46.1" })
    void recipesWithoutThePluginVersionRunWithAVersionKnownToRunThem(String version, String pluginVersion)
            throws Exception {
        recipes("camel-upgrade-recipes", version, null, "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command(version).doCall()).isZero();

        assertThat(command).contains("org.openrewrite.maven:rewrite-maven-plugin:" + pluginVersion + ":run");
    }

    @Test
    void theActiveRecipesOfTheRecipesToRun() throws Exception {
        recipes("camel-upgrade-recipes", "4.25.0", "6.47.0", "4.4.yaml",
                "org.apache.camel.upgrade.camel44.CamelMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");
        UpdateRun run = command("4.25.0");

        assertThat(new CamelUpdate(run.updateMixin, downloader()).activeRecipes())
                .containsExactly("org.apache.camel.upgrade.CamelMigrationRecipe");
    }

    @Test
    void theCompatiblePluginVersionIsTheOneOfTheVersionOfTheJar() throws Exception {
        recipes("camel-upgrade-recipes", "4.23.0", null, "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");
        resolvedVersions.put("LATEST", "4.23.0");

        assertThat(command("LATEST").doCall()).isZero();

        assertThat(command).contains("org.openrewrite.maven:rewrite-maven-plugin:6.46.1:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.23.0");
    }

    @Test
    void aTimestampedSnapshotStaysPinned() throws Exception {
        recipes("camel-upgrade-recipes", "4.25.0-SNAPSHOT", "6.47.0", "latest.yaml",
                "org.apache.camel.upgrade.CamelMigrationRecipe");
        // the downloader gives the base version of the snapshot
        resolvedVersions.put("4.25.0-20261112.143700-31", "4.25.0-SNAPSHOT");

        assertThat(command("4.25.0-20261112.143700-31").doCall()).isZero();

        assertThat(command).contains("org.openrewrite.maven:rewrite-maven-plugin:6.47.0:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.25.0-20261112.143700-31");
    }

    @Test
    void malformedVersionsPropertiesIsAFailure() throws Exception {
        Path jar = repo.resolve("my-recipes.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new ZipEntry("versions.properties"));
            write(out, "other=\\uZZZZ\n");
            out.closeEntry();
        }
        artifacts.put("my-recipes:4.25.0", jar);

        assertThat(command("4.25.0", "--camelArtifact=my-recipes").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains("Cannot read the versions.properties of the Camel upgrade recipes");
        assertThat(command).isNull();
    }

    @Test
    void anUnfilteredPluginVersionIsIgnored() throws Exception {
        recipes("camel-upgrade-recipes", "4.25.0", "@rewrite-maven-plugin.version@",
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command("4.25.0").doCall()).isZero();

        assertThat(command).contains("org.openrewrite.maven:rewrite-maven-plugin:6.46.1:run");
    }

    @Test
    void theOpenRewriteVersionOptionWins() throws Exception {
        recipes("camel-upgrade-recipes", "4.25.0", "6.47.0", "latest.yaml",
                "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command("4.25.0", "--openRewriteVersion=6.46.0").doCall()).isZero();

        assertThat(command).contains("org.openrewrite.maven:rewrite-maven-plugin:6.46.0:run");
    }

    @Test
    void everyRecipeWithoutALatestOne() throws Exception {
        recipes("camel-upgrade-recipes", "4.4.0", null, "4.4.yaml",
                "org.apache.camel.upgrade.camel44.CamelMigrationRecipe");

        assertThat(command("4.4.0").doCall()).isZero();

        assertThat(command).contains("-Drewrite.activeRecipes=org.apache.camel.upgrade.camel44.CamelMigrationRecipe");
    }

    @Test
    void dryRunWithDebugAndExtraRecipes() throws Exception {
        recipes("camel-upgrade-recipes", "4.18.0", null, "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command("4.18.0", "--dryRun", "--debug", "--openRewriteVersion=6.1.0",
                "--extraActiveRecipes=org.example.MyRecipe", "--extraRecipeArtifactCoordinates=org.example:recipes:1.0")
                .doCall()).isZero();

        assertThat(command).contains("-X", "org.openrewrite.maven:rewrite-maven-plugin:6.1.0:dryRun",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.18.0,"
                                                                                                      + "org.example:recipes:1.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelMigrationRecipe,org.example.MyRecipe");
    }

    @Test
    void theExtraRecipesDoNotChangeThePluginVersion() throws Exception {
        recipes("camel-upgrade-recipes", "4.25.0", "6.47.0", "latest.yaml",
                "org.apache.camel.upgrade.CamelMigrationRecipe");
        recipes("recipes", "1.0", "6.0.0", "my.yaml", "org.apache.camel.upgrade.MyRecipe");

        assertThat(command("4.25.0", "--extraActiveRecipes=org.apache.camel.upgrade.MyRecipe",
                "--extraRecipeArtifactCoordinates=org.apache.camel.upgrade:recipes:1.0").doCall()).isZero();

        assertThat(command).contains("org.openrewrite.maven:rewrite-maven-plugin:6.47.0:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.25.0,"
                                                                                              + "org.apache.camel.upgrade:recipes:1.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelMigrationRecipe,org.apache.camel.upgrade.MyRecipe");
        assertThat(downloaded).containsExactly("camel-upgrade-recipes:4.25.0");
    }

    @Test
    void springBootUsesItsRecipes() throws Exception {
        recipes("camel-spring-boot-upgrade-recipes", "4.18.0", null, "latest.yaml",
                "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");
        recipes("camel-upgrade-recipes", "4.18.0", null, "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command("4.18.0", "--runtime=spring-boot").doCall()).isZero();

        assertThat(command).contains(
                "org.openrewrite.maven:rewrite-maven-plugin:6.46.1:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-spring-boot-upgrade-recipes:4.18.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");
    }

    @Test
    void springBootRunsWithThePluginVersionOfTheCamelRecipesOfTheSameVersion() throws Exception {
        recipes("camel-spring-boot-upgrade-recipes", "4.25.0", null, "latest.yaml",
                "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");
        recipes("camel-upgrade-recipes", "4.25.0", "6.47.0", "latest.yaml",
                "org.apache.camel.upgrade.CamelMigrationRecipe");
        recipes("camel-upgrade-recipes", "4.26.0", "6.50.0", "latest.yaml",
                "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command("4.25.0", "--runtime=spring-boot").doCall()).isZero();

        assertThat(command).contains(
                "org.openrewrite.maven:rewrite-maven-plugin:6.47.0:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-spring-boot-upgrade-recipes:4.25.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");
        assertThat(downloaded).containsExactly("camel-spring-boot-upgrade-recipes:4.25.0", "camel-upgrade-recipes:4.25.0");
    }

    @Test
    void springBootOfAnOlderReleaseRunsWithAVersionKnownToRunIt() throws Exception {
        recipes("camel-spring-boot-upgrade-recipes", "4.9.0", null, "latest.yaml",
                "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");
        recipes("camel-upgrade-recipes", "4.9.0", null, "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command("4.9.0", "--runtime=spring-boot").doCall()).isZero();

        assertThat(command).contains("org.openrewrite.maven:rewrite-maven-plugin:6.0.4:run");
    }

    @Test
    void springBootWithTheOpenRewriteVersionOptionDoesNotNeedTheCamelRecipes() throws Exception {
        recipes("camel-spring-boot-upgrade-recipes", "4.25.0", null, "latest.yaml",
                "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");

        assertThat(command("4.25.0", "--runtime=spring-boot", "--openRewriteVersion=6.46.0").doCall()).isZero();

        assertThat(command).contains("org.openrewrite.maven:rewrite-maven-plugin:6.46.0:run");
        assertThat(downloaded).containsExactly("camel-spring-boot-upgrade-recipes:4.25.0");
    }

    @Test
    void springBootWithoutTheCamelRecipesOfTheSameVersionIsAFailure() throws Exception {
        recipes("camel-spring-boot-upgrade-recipes", "4.25.0", null, "latest.yaml",
                "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");

        assertThat(command("4.25.0", "--runtime=spring-boot").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput())
                .contains("Cannot find the Camel upgrade recipes org.apache.camel.upgrade:camel-upgrade-recipes:4.25.0");
        assertThat(command).isNull();
    }

    @Test
    void springBootWhenTheCamelRecipesOfTheSameVersionCannotBeDownloadedIsAFailure() throws Exception {
        recipes("camel-spring-boot-upgrade-recipes", "4.25.0", null, "latest.yaml",
                "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");
        unresolvable = "camel-upgrade-recipes:4.25.0";

        assertThat(command("4.25.0", "--runtime=spring-boot").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains(
                "Cannot download the Camel upgrade recipes org.apache.camel.upgrade:camel-upgrade-recipes:4.25.0, which the "
                                                 + "Camel Spring Boot upgrade recipes need");
        // the repository URLs can have credentials
        assertThat(printer.getOutput()).doesNotContain("secret");
        assertThat(command).isNull();
    }

    @Test
    void customRecipesRunWithTheirOwnPluginVersion() throws Exception {
        recipes("my-recipes", "4.25.0", "6.48.0", "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command("4.25.0", "--camelArtifact=my-recipes").doCall()).isZero();

        assertThat(command).contains("org.openrewrite.maven:rewrite-maven-plugin:6.48.0:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:my-recipes:4.25.0");
    }

    @Test
    void customSpringBootRecipesWithoutThePluginVersionDoNotNeedTheCamelRecipes() throws Exception {
        recipes("my-spring-boot-recipes", "4.24.0", null, "latest.yaml",
                "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");

        assertThat(command("4.24.0", "--runtime=spring-boot", "--camelSpringBootArtifact=my-spring-boot-recipes")
                .doCall()).isZero();

        assertThat(command).contains("org.openrewrite.maven:rewrite-maven-plugin:6.46.1:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:my-spring-boot-recipes:4.24.0");
        assertThat(downloaded).containsExactly("my-spring-boot-recipes:4.24.0");
    }

    @Test
    void versionWithoutRecipesIsAFailure() throws Exception {
        assertThat(command("9.9.9").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains("There are no Camel upgrade recipes that update to Camel 9.9.9")
                .contains("No release of the recipes was found in Maven Central or in the repositories of --repos");
        assertThat(command).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "4.24.0", "4.14.0.1", "4.12.1" })
    void aReleaseOfTheRecipesRunsItsLatestRecipe(String version) throws Exception {
        release("camel-upgrade-recipes", version, Map.of("camel4.18.lts.version", "4.18.6"),
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command(version).doCall()).isZero();

        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:" + version,
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelMigrationRecipe");
        // the releases are not looked up
        assertThat(releaseLookups).isZero();
    }

    @Test
    void aReleaseOfTheRecipesWithoutALatestRecipeRunsEveryRecipe() throws Exception {
        // 4.8.0 has no latest.yaml
        release("camel-upgrade-recipes", "4.8.0", null,
                "4.4.yaml", "org.apache.camel.upgrade.camel44.CamelMigrationRecipe",
                "4.8.yaml", "org.apache.camel.upgrade.camel48.CamelMigrationRecipe");

        assertThat(command("4.8.0").doCall()).isZero();

        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.8.0");
        assertThat(command).anySatisfy(arg -> assertThat(arg).startsWith("-Drewrite.activeRecipes=")
                .contains("org.apache.camel.upgrade.camel44.CamelMigrationRecipe",
                        "org.apache.camel.upgrade.camel48.CamelMigrationRecipe"));
        assertThat(releaseLookups).isZero();
    }

    @Test
    void theDefaultVersionIsTheOneOfTheCli() throws Exception {
        cliVersion = "4.24.0";
        release("camel-upgrade-recipes", "4.24.0", null,
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command().doCall()).isZero();

        assertThat(printer.getOutput()).contains("Updating to Camel 4.24.0, the version of this Camel CLI");
        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.24.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelMigrationRecipe");
    }

    @Test
    void theVersionOfTheCommandLineWinsOverTheOneOfTheCli() throws Exception {
        cliVersion = "4.24.0";
        release("camel-upgrade-recipes", "4.23.0", null,
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");

        assertThat(command("4.23.0").doCall()).isZero();

        assertThat(printer.getOutput()).doesNotContain("the version of this Camel CLI");
        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.23.0");
    }

    @Test
    void theDefaultVersionOfAnLtsCliIsItsLtsRelease() throws Exception {
        cliVersion = "4.18.6";
        ltsReleases();

        assertThat(command("--runtime=spring-boot").doCall()).isZero();

        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-spring-boot-upgrade-recipes:4.24.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe");
    }

    @Test
    void aSnapshotCliNeedsTheVersion() throws Exception {
        cliVersion = "4.25.0-SNAPSHOT";
        assertThat(command().doCall()).isEqualTo(CommandLine.ExitCode.USAGE);

        assertThat(printer.getOutput())
                .contains("This Camel CLI is 4.25.0-SNAPSHOT, not a release: give the version to update to");
        assertThat(download).isNull();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", " " })
    void aCliWithoutVersionNeedsTheVersion(String version) throws Exception {
        cliVersion = version;
        assertThat(command().doCall()).isEqualTo(CommandLine.ExitCode.USAGE);

        assertThat(printer.getOutput()).contains("Cannot determine the Camel version of this Camel CLI");
    }

    @Test
    void quarkusStillNeedsTheVersion() throws Exception {
        cliVersion = "4.24.0";
        assertThat(command("--runtime=quarkus", "--quarkusMavenPluginVersion=3.33.2").doCall())
                .isEqualTo(CommandLine.ExitCode.USAGE);

        assertThat(printer.getOutput()).contains("The version to update to is required with --runtime=quarkus");
        // nothing is resolved
        assertThat(download).isNull();
        assertThat(command).isNull();
    }

    @Test
    void anLtsReleaseRunsTheLtsRecipeOfTheNewestReleaseThatUpdatesToIt() throws Exception {
        ltsReleases();

        assertThat(command("4.18.6").doCall()).isZero();

        // the recipes 4.24.0, not 4.18.6, and its LTS recipe, not the latest one, with the plugin known to run 4.24.0
        assertThat(command).contains(
                "org.openrewrite.maven:rewrite-maven-plugin:6.46.1:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.24.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
    }

    @Test
    void anLtsReleaseRunsWithThePluginVersionOfTheRecipesThatUpdateToIt() throws Exception {
        ltsReleases();
        // the recipes 4.24.0 declare the rewrite-maven-plugin version that runs them
        release("camel-upgrade-recipes", "4.24.0",
                Map.of("camel4.18.lts.version", "4.18.6", "rewrite-maven-plugin.version", "6.47.0"),
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe");

        assertThat(command("4.18.6").doCall()).isZero();

        // the plugin version of the recipes 4.24.0 that run, not of 4.18.6, which has no recipes
        assertThat(command).contains(
                "org.openrewrite.maven:rewrite-maven-plugin:6.47.0:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.24.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.Camel418LTSMigrationRecipe");

        // Spring Boot: the plugin version of the Camel recipes of the same release
        command = null;
        assertThat(command("4.18.6", "--runtime=spring-boot").doCall()).isZero();

        assertThat(command).contains(
                "org.openrewrite.maven:rewrite-maven-plugin:6.47.0:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-spring-boot-upgrade-recipes:4.24.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe");
    }

    @Test
    void thePublicActiveRecipesAreTheOnesTheCommandRuns() throws Exception {
        ltsReleases();
        UpdateRun run = command("4.18.6");

        try (MavenDependencyDownloader downloader = downloader()) {
            downloader.start();
            List<String> recipes = new CamelUpdate(run.updateMixin, downloader).activeRecipes();
            assertThat(recipes).containsExactly("org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
            // a list that callers can add recipes to, as before
            recipes.add("org.example.MyRecipe");
            assertThat(recipes).hasSize(2);
        }
    }

    @Test
    void anOlderLtsReleaseRunsTheRecipesThatUpdateToIt() throws Exception {
        ltsReleases();

        assertThat(command("4.18.5").doCall()).isZero();

        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.23.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
    }

    @Test
    void anLtsReleaseOfSeveralReleasesRunsTheNewestOne() throws Exception {
        ltsReleases();
        // a later release that updates to the same 4.22.3
        release("camel-upgrade-recipes", "4.25.0",
                Map.of("camel4.18.lts.version", "4.18.7", "camel4.22.lts.version", "4.22.3"),
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe",
                "4.22LTS.yaml", "org.apache.camel.upgrade.Camel422LTSMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");
        // in no particular order, and twice (from two repositories)
        releases.put("camel-upgrade-recipes", List.of("4.24.0", "4.25.0", "4.22.0", "4.23.0", "4.24.0", "4.14.0.1"));

        assertThat(command("4.22.3").doCall()).isZero();

        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.25.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.Camel422LTSMigrationRecipe");
    }

    @Test
    void theReleasesOfMavenCentralAndOfTheOtherRepositories() throws Exception {
        ltsReleases();
        // a release in a staging repository only
        release("camel-upgrade-recipes", "4.25.0",
                Map.of("camel4.18.lts.version", "4.18.7", "camel4.22.lts.version", "4.22.4"),
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe",
                "4.22LTS.yaml", "org.apache.camel.upgrade.Camel422LTSMigrationRecipe");
        List<String> central = new ArrayList<>(releases.get("camel-upgrade-recipes"));
        central.remove("4.25.0");
        releases.put("camel-upgrade-recipes", central);
        repositoryReleases.put("https://staging.example.org/repo",
                Map.of("camel-upgrade-recipes", List.of("4.25.0", "4.24.0")));

        assertThat(command("4.22.4", "--repos=https://other.example.org/repo,https://staging.example.org/repo")
                .doCall()).isZero();
        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.25.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.Camel422LTSMigrationRecipe");

        // the release of Maven Central for an older version
        assertThat(command("4.18.5", "--repos=https://staging.example.org/repo").doCall()).isZero();
        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.23.0");
    }

    @Test
    void theReleasesOfAKnownRepositoryByItsName() throws Exception {
        ltsReleases();
        // a release in the Red Hat repository only, which --repos=redhat names, as for the downloads
        release("camel-upgrade-recipes", "4.25.0", Map.of("camel4.18.lts.version", "4.18.7"),
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
        List<String> central = new ArrayList<>(releases.get("camel-upgrade-recipes"));
        central.remove("4.25.0");
        releases.put("camel-upgrade-recipes", central);
        repositoryReleases.put("https://maven.repository.redhat.com/ga", Map.of("camel-upgrade-recipes", List.of("4.25.0")));

        assertThat(command("4.18.7", "--repos=redhat").doCall()).isZero();
        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.25.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
    }

    @Test
    void anLtsVersionOfAnotherLineIsNotATarget() throws Exception {
        ltsReleases();
        // the 4.18 entry of this versions.properties is a version of the 4.22 line
        release("camel-upgrade-recipes", "4.25.0", Map.of("camel4.18.lts.version", "4.22.4"),
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe");

        assertThat(command("4.22.4").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains("There are no Camel upgrade recipes that update to Camel 4.22.4")
                .doesNotContain("(4.22.4, 4.22.3");
        assertThat(command).isNull();
    }

    @Test
    void theLtsRecipesOfTheReleasesBefore423AreNotUsed() throws Exception {
        ltsReleases();

        // 4.22.0 updates to 4.18.3, but its Spring Boot recipe moves the BOM to 4.22.0
        assertThat(command("4.18.3").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains("There are no Camel upgrade recipes that update to Camel 4.18.3")
                .contains("the releases of the recipes (4.24.0, 4.23.0, 4.22.0)")
                .contains("the LTS releases that their LTS recipes update to (4.22.3, 4.18.6, 4.18.5, 4.10.6)")
                .doesNotContain("come with a later release");
        assertThat(command).isNull();
    }

    @Test
    void anLtsReleaseWhenTheMissingRecipesFailAsWithTheRealDownloader() throws Exception {
        ltsReleases();
        missingFails = true;

        assertThat(command("4.18.6").doCall()).isZero();

        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.24.0");
    }

    @Test
    void springBootRunsItsLtsRecipe() throws Exception {
        ltsReleases();

        assertThat(command("4.18.6", "--runtime=spring-boot").doCall()).isZero();

        assertThat(command).contains(
                "org.openrewrite.maven:rewrite-maven-plugin:6.46.1:run",
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-spring-boot-upgrade-recipes:4.24.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe");
    }

    @Test
    void anLtsLineWithoutASpringBootRecipe() throws Exception {
        ltsReleases();

        assertThat(command("4.10.6").doCall()).isZero();
        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.24.0",
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.Camel410LTSMigrationRecipe");

        command = null;
        assertThat(command("4.10.6", "--runtime=spring-boot").doCall()).isEqualTo(-1);
        assertThat(printer.getOutput())
                .contains("There are no Camel upgrade recipes for Spring Boot that update to Camel 4.10.6")
                .contains("the LTS releases that their LTS recipes update to (4.22.3, 4.18.6, 4.18.5)")
                .contains("the recipes 4.24.0 update Camel to 4.10.6, but have no "
                          + "org.apache.camel.upgrade.CamelSpringBoot410LTSMigrationRecipe");
        assertThat(command).isNull();
    }

    @Test
    void aVersionWithoutRecipesYet() throws Exception {
        cliVersion = "4.22.4";
        ltsReleases();

        assertThat(command().doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains("There are no Camel upgrade recipes that update to Camel 4.22.4")
                .contains("The recipes that update to a new Camel release come with a later release of the Camel"
                          + " upgrade recipes");
    }

    @Test
    void theReleasesCannotBeListed() throws Exception {
        missingFails = true;
        releasesFailure = downloadFailure();

        assertThat(command("4.18.6", "--repos=https://user:secret@repo.example.com/maven2").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput())
                .contains("Cannot download the Camel upgrade recipes org.apache.camel.upgrade:camel-upgrade-recipes:4.18.6,"
                          + " and the releases of the recipes cannot be looked up either (the releases cannot be listed"
                          + " from these Maven repositories: Maven Central, https://repo.example.com)")
                .doesNotContain("There are no Camel upgrade recipes")
                // the repository URLs can have credentials
                .doesNotContain("secret");
    }

    @Test
    void aSelectorThatCannotBeDownloadedIsNotAnLtsRelease() throws Exception {
        ltsReleases();
        missingFails = true;
        resolvedVersions.put("LATEST", "4.25.0");

        assertThat(command("LATEST").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains("Cannot download what the update to Camel LATEST needs")
                .doesNotContain("There are no Camel upgrade recipes");
        assertThat(releaseLookups).isZero();
    }

    @Test
    void aVersionRangeIsTheNewestVersionItAllows() throws Exception {
        ltsReleases();
        // Maven takes the newest release of the range, such as 4.22.2
        Files.writeString(project.resolve("pom.xml"), corePom("[4.18.0,4.22.2]"));

        assertThat(command("4.18.5").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput())
                .contains("The project uses Camel [4.18.0,4.22.2] (property camel.version in pom.xml), which allows"
                          + " versions newer than 4.18.5")
                .contains("Give a version that is not older than 4.22.2");
        assertThat(command).isNull();
    }

    @Test
    void aVersionRangeWithoutAnUpperBoundIsNewerThanAnyVersion() throws Exception {
        ltsReleases();
        Files.writeString(project.resolve("pom.xml"), corePom("[4.18.0,)"));

        assertThat(command("4.18.6").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput())
                .contains("The project uses Camel [4.18.0,) (property camel.version in pom.xml), which allows versions"
                          + " newer than 4.18.6")
                .contains("Give the project a Camel version, or a version range with an upper bound, first.");
        assertThat(command).isNull();
    }

    @Test
    void theReleasesAreLookedUpWithFreshMetadata() throws Exception {
        ltsReleases();

        assertThat(command("4.18.6").doCall()).isZero();

        // not the metadata downloaded before, which may not have the latest releases
        assertThat(freshReleases).isTrue();
    }

    @Test
    void springBootUpdatesToTheLtsReleasesOfTheCamelRecipesItDependsOn() throws Exception {
        ltsReleases();
        // other Camel recipes, which Camel Main runs, but not the Camel Spring Boot recipes
        release("my-recipes", "4.24.0", Map.of("camel4.18.lts.version", "4.18.7"),
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe");

        assertThat(command("4.18.7", "--runtime=spring-boot", "--camelArtifact=my-recipes").doCall())
                .isEqualTo(-1);
        assertThat(printer.getOutput())
                .contains("There are no Camel upgrade recipes for Spring Boot that update to Camel 4.18.7");

        assertThat(command("4.18.6", "--runtime=spring-boot", "--camelArtifact=my-recipes").doCall()).isZero();
        assertThat(command).contains(
                "-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe");
    }

    @Test
    void whenNoReleaseCanBeListedTheDownloadFailureTellsWhy() throws Exception {
        // Maven Central has no release, and the other repository cannot be reached
        missingFails = true;
        failingRepositories.add("https://user:secret@repo.example.com/maven2");

        assertThat(command("4.18.6", "--repos=https://user:secret@repo.example.com/maven2").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput())
                .contains("Cannot download the Camel upgrade recipes org.apache.camel.upgrade:camel-upgrade-recipes:4.18.6,"
                          + " and no release of the recipes can be listed either (the releases cannot be listed from these"
                          + " Maven repositories: https://repo.example.com)")
                .doesNotContain("There are no Camel upgrade recipes")
                .doesNotContain("secret");
        assertThat(command).isNull();
    }

    @Test
    void aRepositoryThatCannotBeReachedIsNotAnAbsenceOfRecipes() throws Exception {
        // the releases are listed from Maven Central, but another repository cannot be reached
        ltsReleases();
        missingFails = true;
        failingRepositories.add("https://user:secret@repo.example.com/maven2");

        assertThat(command("4.18.4", "--repos=https://user:secret@repo.example.com/maven2").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput())
                .contains("Cannot find out whether Camel upgrade recipes update to Camel 4.18.4, as the releases of the"
                          + " recipes cannot be listed from these Maven repositories: https://repo.example.com.")
                .contains("the LTS releases that their LTS recipes update to (4.22.3, 4.18.6, 4.18.5, 4.10.6)")
                .doesNotContain("There are no Camel upgrade recipes")
                .doesNotContain("secret");
        assertThat(command).isNull();
    }

    @Test
    void aReleaseOfTheRecipesThatCannotBeReadIsNotAnAbsenceOfRecipes() throws Exception {
        ltsReleases();
        missingFails = true;
        // the release that updates to 4.18.5 is listed, but its jar cannot be downloaded
        artifacts.remove("camel-upgrade-recipes:4.23.0");

        assertThat(command("4.18.5").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput())
                .contains("Cannot find out whether Camel upgrade recipes update to Camel 4.18.5, as some releases of the"
                          + " recipes cannot be read: cannot download org.apache.camel.upgrade:camel-upgrade-recipes:4.23.0")
                .doesNotContain("There are no Camel upgrade recipes");
        assertThat(command).isNull();
    }

    @Test
    void aReleaseOfTheRecipesThatCannotBeDownloaded() throws Exception {
        ltsReleases();
        artifacts.remove("camel-upgrade-recipes:4.23.0");
        missingFails = true;

        assertThat(command("4.23.0").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains("Cannot download what the update to Camel 4.23.0 needs")
                .doesNotContain("There are no Camel upgrade recipes")
                .doesNotContain("Cannot resolve dependencies in");
    }

    @Test
    void latestAndReleaseAreCheckedOnceResolved() throws Exception {
        recipes("camel-upgrade-recipes", "4.23.0", null, "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");
        resolvedVersions.put("LATEST", "4.23.0");
        resolvedVersions.put("RELEASE", "4.23.0");
        Files.writeString(project.resolve("pom.xml"), corePom("4.10.0"));

        // not compared with the words LATEST and RELEASE
        assertThat(command("LATEST").doCall()).isZero();
        assertThat(command).contains(
                "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.23.0");
        command = null;
        assertThat(command("RELEASE").doCall()).isZero();
        assertThat(command).isNotNull();

        // but with the version they resolve to
        command = null;
        Files.writeString(project.resolve("pom.xml"), corePom("4.24.0"));
        assertThat(command("LATEST").doCall()).isEqualTo(-1);
        assertThat(printer.getOutput()).contains("The project uses Camel 4.24.0 (property camel.version in pom.xml),"
                                                 + " which is newer than 4.23.0 (LATEST): camel update run does not"
                                                 + " downgrade a project");
        assertThat(command).isNull();
    }

    @Test
    void aProjectOnANewerPatchReleaseIsNotDowngraded() throws Exception {
        ltsReleases();
        Files.writeString(project.resolve("pom.xml"), corePom("4.18.7"));

        assertThat(command("4.18.6").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains("The project uses Camel 4.18.7 (property camel.version in pom.xml),"
                                                 + " which is newer than 4.18.6: camel update run does not downgrade a"
                                                 + " project");
        assertThat(command).isNull();
        assertThat(download).isNull();
    }

    @Test
    void aProjectOnANewerMinorReleaseIsNotDowngradedToTheVersionOfTheCli() throws Exception {
        cliVersion = "4.18.6";
        ltsReleases();
        Files.writeString(project.resolve("pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>com.example</groupId><artifactId>sb-app</artifactId><version>1.0.0</version>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.apache.camel.springboot</groupId><artifactId>camel-spring-boot-bom</artifactId>
                    <version>4.22.0</version><type>pom</type><scope>import</scope>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """);

        assertThat(command("--runtime=spring-boot").doCall()).isEqualTo(-1);

        assertThat(printer.getOutput()).contains("The project uses Camel 4.22.0 "
                                                 + "(org.apache.camel.springboot:camel-spring-boot-bom in pom.xml), which"
                                                 + " is newer than 4.18.6, the version of this Camel CLI");
        assertThat(command).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "4.18.0", "4.18.6" })
    void aProjectOnAnOlderOrTheSameReleaseIsUpdated(String current) throws Exception {
        ltsReleases();
        Files.writeString(project.resolve("pom.xml"), corePom(current));

        assertThat(command("4.18.6").doCall()).isZero();

        assertThat(command).contains("-Drewrite.activeRecipes=org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
    }

    @Test
    void quarkusLooksUpTheCamelQuarkusVersionsAsBefore() throws Exception {
        // the fresh metadata is for the releases of the recipes of Camel Main and Spring Boot
        quarkusVersions.add(new String[] { "4.18.0", "3.33.2" });

        assertThat(command("4.18.0", "--runtime=quarkus", "--quarkusMavenPluginVersion=3.33.2").doCall()).isZero();

        assertThat(quarkusFresh).isFalse();
        assertThat(command).contains("io.quarkus:quarkus-maven-plugin:3.33.2:update");
    }

    @Test
    void quarkusRunsTheQuarkusUpdateOfTheStreamOfTheCamelVersion() throws Exception {
        quarkusVersions.add(new String[] { "4.14.0", "3.27.1" });
        quarkusVersions.add(new String[] { "4.18.0", "3.33.2" });

        assertThat(command("4.18.0", "--runtime=quarkus", "--quarkusMavenPluginVersion=3.33.2").doCall()).isZero();

        assertThat(command).contains("io.quarkus:quarkus-maven-plugin:3.33.2:update", "-Dstream=3.33",
                "-DrewriteFullRun");
    }

    @Test
    void theExitCodeOfMaven() throws Exception {
        recipes("camel-upgrade-recipes", "4.18.0", null, "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");
        UpdateRun command = new UpdateRun(new CamelJBangMain().withPrinter(printer)) {
            @Override
            protected MavenDependencyDownloader createDownloader() {
                return downloader();
            }

            @Override
            protected int executeCommand(List<String> command) {
                return 1;
            }
        };
        CommandLine.populateCommand(command, "4.18.0");
        command.projectDir = project;

        assertThat(command.doCall()).isEqualTo(1);
    }

    private UpdateRun command(String... args) {
        UpdateRun command = new UpdateRun(new CamelJBangMain().withPrinter(printer)) {
            @Override
            protected MavenDependencyDownloader createDownloader() {
                return downloader();
            }

            @Override
            protected int executeCommand(List<String> command) {
                UpdateRunTest.this.command = command;
                return 0;
            }

            @Override
            protected String cliCamelVersion() {
                return cliVersion;
            }
        };
        CommandLine.populateCommand(command, args);
        command.projectDir = project;
        return command;
    }

    // a downloader with the recipes and versions of the test, and nothing else
    private MavenDependencyDownloader downloader() {
        return new MavenDependencyDownloader() {
            @Override
            public MavenArtifact downloadArtifact(String groupId, String artifactId, String version) {
                downloaded.add(artifactId + ":" + version);
                download = isDownload();
                if ((artifactId + ":" + version).equals(unresolvable)) {
                    throw new DownloadException("Cannot resolve dependencies in https://user:secret@repo.example.com/maven2");
                }
                version = resolvedVersions.getOrDefault(version, version);
                Path jar = artifacts.getOrDefault(artifactId + ":" + version, artifacts.get(artifactId));
                if (jar == null && missingFails) {
                    throw downloadFailure();
                }
                return jar != null
                        ? new MavenArtifact(
                                MavenGav.parseGav(groupId + ":" + artifactId + ":" + version),
                                jar.toFile())
                        : null;
            }

            @Override
            public List<String[]> resolveAvailableVersions(
                    String groupId, String artifactId, String minimumVersion, String repo) {
                if ("camel-quarkus-catalog".equals(artifactId)) {
                    quarkusFresh = isFresh();
                    return quarkusVersions;
                }
                download = isDownload();
                freshReleases = isFresh();
                releaseLookups++;
                if (releasesFailure != null) {
                    throw releasesFailure;
                }
                if (failingRepositories.contains(repo)) {
                    throw downloadFailure();
                }
                Map<String, List<String>> map = repo == null ? releases : repositoryReleases.getOrDefault(repo, Map.of());
                return map.getOrDefault(artifactId, List.of()).stream().map(v -> new String[] { v, null }).toList();
            }

            @Override
            public RepositoryResolver getRepositoryResolver() {
                // the known repositories, such as redhat
                DefaultRepositoryResolver resolver = new DefaultRepositoryResolver();
                resolver.build();
                return resolver;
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

    // a jar of recipes, with pairs of the file name and the name of the recipe in it, and a versions.properties with the
    // rewrite-maven-plugin version when not null (the Spring Boot recipes have no versions.properties)
    private Path recipes(String artifactId, String version, String pluginVersion, String... files) throws Exception {
        Path jar = repo.resolve(artifactId + "-" + version + ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            if (!artifactId.contains("spring-boot")) {
                out.putNextEntry(new ZipEntry("versions.properties"));
                write(out, "camel.latest.version=" + version + "\n");
                if (pluginVersion != null) {
                    write(out, "rewrite-maven-plugin.version=" + pluginVersion + "\n");
                }
                out.closeEntry();
            }
            for (int i = 0; i < files.length; i += 2) {
                out.putNextEntry(new ZipEntry("META-INF/rewrite/" + files[i]));
                // with the line separator of the platform, which Recipe splits the yaml with
                String nl = System.lineSeparator();
                write(out, "---" + nl + "type: specs.openrewrite.org/v1beta/recipe" + nl + "name: " + files[i + 1] + nl
                           + "displayName: Migrates Camel" + nl);
                out.closeEntry();
            }
        }
        artifacts.put(artifactId + ":" + version, jar);
        return jar;
    }

    // a release of recipes, listed in the metadata of the artifact: the versions.properties (or null), and pairs of the
    // file name and the name of the recipe in it
    private void release(String artifactId, String version, Map<String, String> versionsProperties, String... files)
            throws Exception {
        Path jar = RecipesJars.write(repo.resolve(artifactId + "-" + version + ".jar"), versionsProperties, files);
        artifacts.put(artifactId + ":" + version, jar);
        List<String> list = new ArrayList<>(releases.getOrDefault(artifactId, List.of()));
        list.add(version);
        releases.put(artifactId, list);
    }

    // the releases of the recipes as on Maven Central, with the LTS versions of their versions.properties
    private void ltsReleases() throws Exception {
        // before 4.23.0: the Spring Boot LTS recipe moves the Camel Spring Boot BOM to the version of the release
        release("camel-upgrade-recipes", "4.22.0",
                Map.of("camel4.10.lts.version", "4.10.6", "camel4.18.lts.version", "4.18.3"),
                "4.10LTS.yaml", "org.apache.camel.upgrade.Camel410LTSMigrationRecipe",
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");
        release("camel-upgrade-recipes", "4.24.0",
                Map.of("camel.latest.version", "4.24.0", "camel4.10.lts.version", "4.10.6",
                        "camel4.18.lts.version", "4.18.6", "camel4.22.lts.version", "4.22.3"),
                "4.10LTS.yaml", "org.apache.camel.upgrade.Camel410LTSMigrationRecipe",
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe",
                "4.22LTS.yaml", "org.apache.camel.upgrade.Camel422LTSMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");
        release("camel-upgrade-recipes", "4.23.0",
                Map.of("camel.latest.version", "4.23.0", "camel4.10.lts.version", "4.10.6",
                        "camel4.18.lts.version", "4.18.5"),
                "4.10LTS.yaml", "org.apache.camel.upgrade.Camel410LTSMigrationRecipe",
                "4.18LTS.yaml", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelMigrationRecipe");
        // no Spring Boot recipe for the 4.10 LTS line
        release("camel-spring-boot-upgrade-recipes", "4.22.0", null,
                "4.18LTS.yaml", "org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");
        release("camel-spring-boot-upgrade-recipes", "4.24.0", null,
                "4.18LTS.yaml", "org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe",
                "4.22LTS.yaml", "org.apache.camel.upgrade.CamelSpringBoot422LTSMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");
        release("camel-spring-boot-upgrade-recipes", "4.23.0", null,
                "4.18LTS.yaml", "org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe",
                "latest.yaml", "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");
    }

    private static String corePom(String camelVersion) {
        return """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>com.example</groupId><artifactId>core-app</artifactId><version>1.0.0</version>
                  <properties><camel.version>%s</camel.version></properties>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId>
                    <version>${camel.version}</version><type>pom</type><scope>import</scope>
                  </dependency></dependencies></dependencyManagement>
                  <dependencies><dependency><groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId></dependency></dependencies>
                </project>
                """
                .formatted(camelVersion);
    }

    // a failure of the real downloader: its message lists the repositories, which can have credentials
    private DownloadException downloadFailure() {
        MavenResolutionException cause = new MavenResolutionException("Could not find artifact");
        cause.getRepositories().add("https://repo1.maven.org/maven2");
        if (unreachable) {
            cause.getRepositories()
                    .add("https://user:secret@repo.example.com:8443/secret-token/maven2?token=secret (not reachable)");
        }
        return new DownloadException("Cannot resolve dependencies in " + String.join(", ", cause.getRepositories()), cause);
    }

    private static void write(OutputStream out, String text) throws Exception {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }
}
