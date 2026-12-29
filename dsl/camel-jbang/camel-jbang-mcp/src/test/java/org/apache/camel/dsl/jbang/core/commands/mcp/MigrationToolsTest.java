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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;

import io.quarkiverse.mcp.server.ToolCallException;
import org.apache.camel.main.download.DownloadException;
import org.apache.camel.main.download.MavenDependencyDownloader;
import org.apache.camel.tooling.maven.MavenArtifact;
import org.apache.camel.tooling.maven.MavenGav;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrationToolsTest {

    private final MigrationTools tools;

    @TempDir
    Path dir;

    // the Maven repositories of the test: the releases of each artifact of the recipes, and their jars
    private final Map<String, List<String>> releases = new HashMap<>();
    private final Map<String, Path> jars = new HashMap<>();
    private DownloadException releasesFailure;
    private int releaseLookups;

    MigrationToolsTest() {
        tools = new MigrationTools() {
            @Override
            MavenDependencyDownloader createDownloader() {
                return downloader();
            }
        };
        tools.migrationData = new MigrationData();
        tools.catalogService = new CatalogService();
    }

    // ---- Compatibility and recipes ----

    @Test
    void compatibilityTakesTheJavaRequirementFromTheReleaseData() {
        // the catalog's release data: 4.20 supports Java 17, 21 and 25; 4.0 needs Java 17
        MigrationTools.MigrationRecipesResult java17
                = tools.camel_migration_recipes("main", "4.18.0", "4.20.0", "17", null, null);
        assertThat(java17.compatible()).isTrue();
        assertThat(java17.javaCompatibility().requiredVersion()).isEqualTo("17");
        assertThat(java17.javaCompatibility().supportedVersions()).isEqualTo("17, 21, 25");

        MigrationTools.MigrationRecipesResult java11
                = tools.camel_migration_recipes("main", "3.20.0", "4.0.0", "11", null, null);
        assertThat(java11.compatible()).isFalse();
        assertThat(java11.javaUpgradeSuggestions()).singleElement().asString().contains("requires Java 17+");
        assertThat(java11.mavenCommands()).isNotEmpty();
        assertThat(java11.nextStep()).contains("Java");
    }

    @Test
    void compatibilityHasNoJavaRequirementForAVersionNewerThanTheCatalog() {
        // the catalog only learns a release once it is out: the next minor version may drop a JDK version (as 4.24
        // drops Java 17), so the newest release must not tell its Java requirement
        String latest = CamelReleases.latest(tools.catalogService.getDefaultCatalog());
        String[] parts = latest.split("\\.");
        String nextMinor = parts[0] + "." + (Integer.parseInt(parts[1]) + 1) + ".0";

        MigrationTools.MigrationRecipesResult result
                = tools.camel_migration_recipes("main", latest, nextMinor, "17", null, null);
        assertThat(result.javaCompatibility()).isNull();
        assertThat(result.compatible()).isNull();
        assertThat(result.warnings()).singleElement().asString()
                .contains("no release data for Camel " + nextMinor).contains("camel_version_list");

        // a patch release of a known minor version takes the Java requirement of that minor version
        String patch = parts[0] + "." + parts[1] + ".99";
        MigrationTools.MigrationRecipesResult samePatch
                = tools.camel_migration_recipes("main", latest, patch, "17", null, null);
        assertThat(samePatch.javaCompatibility()).isNotNull();
        assertThat(samePatch.warnings()).noneMatch(w -> w.contains("no release data"));
    }

    @Test
    void recipesListTheGuidesOfTheVersionJump() {
        assertThat(tools.camel_migration_recipes("main", "2.25.0", "4.22.0", "17", null, null).migrationGuideUrls())
                .containsExactlyElementsOf(guides("migration-and-upgrade", "camel-3-migration", "camel-4-migration"));
        assertThat(tools.camel_migration_recipes("main", "3.22.0", "4.22.0", "17", null, null).migrationGuideUrls())
                .containsExactlyElementsOf(guides("migration-and-upgrade", "camel-4-migration"));
        assertThat(tools.camel_migration_recipes("main", "3.14.0", "3.22.0", "17", null, null).migrationGuideUrls())
                .containsExactlyElementsOf(guides("migration-and-upgrade", "camel-3x-upgrade"));

        MigrationTools.MigrationRecipesResult minor
                = tools.camel_migration_recipes("main", "4.14.0", "4.20.0", "17", null, null);
        assertThat(minor.migrationGuideUrls())
                .containsExactlyElementsOf(guides("migration-and-upgrade", "camel-4x-upgrade"));
        assertThat(minor.warnings()).isEmpty();
    }

    private List<String> guides(String... names) {
        return Stream.of(names).map(n -> tools.migrationData.getMigrationGuide(n).url()).toList();
    }

    @Test
    void recipesRequireTheCurrentVersion() {
        assertThatThrownBy(() -> tools.camel_migration_recipes("main", null, "4.22.0", null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("currentVersion");
    }

    @Test
    void anUncheckedJavaVersionIsNeitherCompatibleNorIncompatible() {
        // camel_dependency_check reports the pom.xml text, which may be a placeholder
        for (String javaVersion : new String[] { null, "${java.version}" }) {
            MigrationTools.MigrationRecipesResult result
                    = tools.camel_migration_recipes("main", "3.20.0", "4.20.0", javaVersion, null, null);
            assertThat(result.compatible()).isNull();
            assertThat(result.javaCompatibility()).isNull();
            assertThat(result.javaUpgradeSuggestions()).isEmpty();
            assertThat(result.warnings()).anyMatch(w -> w.startsWith("Java compatibility was not checked"));
            assertThat(result.nextStep()).contains("Java");
        }
    }

    @Test
    void latestIsTheNewestMajorVersion() {
        MigrationTools.MigrationRecipesResult result
                = tools.camel_migration_recipes("main", "4.14.0", "LATEST", "17", null, null);
        assertThat(result.warnings()).noneMatch(w -> w.contains("major version"));
        assertThat(result.migrationGuideUrls())
                .containsExactlyElementsOf(guides("migration-and-upgrade", "camel-4x-upgrade"));
    }

    @Test
    void latestTakesTheJavaRequirementOfTheNewestKnownRelease() {
        String newest = CamelReleases.latest(tools.catalogService.getDefaultCatalog());

        MigrationTools.MigrationRecipesResult result
                = tools.camel_migration_recipes("main", "4.14.0", "LATEST", "11", null, null);

        assertThat(result.compatible()).isFalse();
        assertThat(result.javaUpgradeSuggestions()).singleElement().asString().contains("Camel " + newest + " requires");
        assertThat(result.warnings()).noneMatch(w -> w.contains("no release data"));
        // the recipes may migrate to a release this catalog does not know
        assertThat(result.notes()).anyMatch(n -> n.contains("checked against Camel " + newest));
    }

    @Test
    void anUnreadableVersionIsNotReportedAsAMajorUpgrade() {
        MigrationTools.MigrationRecipesResult result
                = tools.camel_migration_recipes("main", "${camel.version}", "4.20.0", "17", null, null);
        assertThat(result.warnings()).singleElement().asString().contains("${camel.version} is not a version number");
        assertThat(result.migrationGuideUrls()).containsExactlyElementsOf(guides("migration-and-upgrade"));
    }

    @Test
    void recipesUseTheRecipeOfEachArtifact() {
        MigrationTools.MigrationRecipesResult main
                = tools.camel_migration_recipes("main", "4.14.0", "4.22.1", "17", null, null);
        assertThat(main.mavenCommands()).singleElement().asString()
                .contains("rewrite-maven-plugin:dryRun ")
                .contains("org.apache.camel.upgrade:camel-upgrade-recipes:4.22.0 ")
                .endsWith("-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelMigrationRecipe");
        assertThat(main.javaUpgradeSuggestions()).isEmpty();

        MigrationTools.MigrationRecipesResult springBoot
                = tools.camel_migration_recipes("spring-boot", "4.14.0", "4.22.0", "11", false, null);
        assertThat(springBoot.mavenCommands()).singleElement().asString()
                .contains("rewrite-maven-plugin:run ")
                .contains("org.apache.camel.upgrade:camel-spring-boot-upgrade-recipes:4.22.0 ")
                .endsWith("-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelSpringBootMigrationRecipe");
        assertThat(springBoot.javaUpgradeSuggestions()).singleElement().asString()
                .contains("requires Java 17+").contains("UpgradeToJava17");
    }

    @Test
    void quarkusRecipesUseTheQuarkusPlatformVersion() {
        MigrationTools.MigrationRecipesResult pinned
                = tools.camel_migration_recipes("quarkus", "4.14.0", "4.22.0", null, false, "3.27.1");
        assertThat(pinned.mavenCommands()).singleElement().asString()
                .contains("io.quarkus.platform:quarkus-maven-plugin:3.27.1:update -DplatformVersion=3.27.1 -Drewrite=true");

        MigrationTools.MigrationRecipesResult latest
                = tools.camel_migration_recipes("quarkus", "4.14.0", "4.22.0", null, null, null);
        assertThat(latest.mavenCommands()).singleElement().asString()
                .contains("io.quarkus.platform:quarkus-maven-plugin:update -DrewriteDryRun=true")
                .doesNotContain("4.22.0");
        assertThat(latest.notes()).anyMatch(n -> n.contains("camel_version_list") && n.contains("quarkusPlatformVersion"));
    }

    // ---- Guide search ----

    @Test
    void guideSearchAnswersWithTopicEntrySnippetAndNextStep() {
        MigrationTools.GuideSearchResult result = tools.camel_migration_guide_search(
                "CXF SOAP web service migration Camel 2 to 4", 5, "2.25", "4.22");

        assertThat(result.resultCount()).isPositive();
        // among the hits, not necessarily first: the exact rank depends on the wording of the in-range guides
        assertThat(result.results()).anySatisfy(hit -> {
            assertThat(hit.sectionTitle()).startsWith("Migrating Camel applications");
            assertThat(hit.snippet()).isNotBlank().containsIgnoringCase("cxf");
        });
        assertThat(result.results()).extracting(MigrationTools.GuideSnippet::version)
                .noneMatch(v -> v.equals("4.23") || v.equals("4.24"));
        assertThat(result.nextStep()).contains("camel_migration_recipes");
    }

    @Test
    void guideSearchHasTheDataOfAnUpgradeGuideEntry() {
        MigrationTools.GuideSearchResult result = tools.camel_migration_guide_search(
                "sftp uses remote file and directory names as given", 1, "4.18.2", "4.22.3");

        assertThat(result.results()).singleElement().satisfies(hit -> {
            assertThat(hit.sectionTitle()).startsWith("Upgrading from 4.22.2 to 4.22.3 / camel-ftp - ");
            assertThat(hit.components()).containsExactly("camel-ftp");
            assertThat(hit.kind()).isEqualTo("change");
            assertThat(hit.impact()).isEqualTo("breaking");
            assertThat(hit.releases()).containsExactly("4.18.6", "4.22.3", "4.24");
            assertThat(hit.url()).startsWith("https://camel.apache.org/manual/camel-4x-upgrade-guide-4_22.html#_camel_ftp");
        });
    }

    @Test
    void guideSearchNoMatchHintAndInvalidVersion() {
        MigrationTools.GuideSearchResult result
                = tools.camel_migration_guide_search("xyznonexistent12345", null, null, null);

        assertThat(result.resultCount()).isZero();
        assertThat(result.nextStep()).contains("Rephrase").contains("camel_catalog_doc");
        assertThatThrownBy(() -> tools.camel_migration_guide_search("cxf", 3, "latest", null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("currentVersion");
    }

    // ---- LTS recipes ----

    @Test
    void anLtsPatchReleaseUsesTheLtsRecipeOfTheRecipesThatMigrateToIt() throws IOException {
        releases.put("camel-upgrade-recipes", List.of("4.22.0", "4.23.0", "4.24.0"));
        recipes("camel-upgrade-recipes", "4.24.0", "4.18.6", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
        recipes("camel-upgrade-recipes", "4.23.0", "4.18.5", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe");

        MigrationTools.MigrationRecipesResult result
                = tools.camel_migration_recipes("main", "4.18.0", "4.18.6", "17", null, null);
        assertThat(result.mavenCommands()).singleElement().asString()
                .contains("rewrite-maven-plugin:dryRun ")
                .contains("-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:camel-upgrade-recipes:4.24.0 ")
                .endsWith("-Drewrite.activeRecipes=org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
        assertThat(result.notes()).anyMatch(n -> n.contains("exactly Camel 4.18.6") && n.contains("camel update run"))
                .noneMatch(n -> n.contains("set the Camel version afterwards"));

        // an older patch release: the newest recipes release that migrates to exactly it
        assertThat(tools.camel_migration_recipes("main", "4.18.0", "4.18.5", "17", null, null).mavenCommands())
                .singleElement().asString()
                .contains("org.apache.camel.upgrade:camel-upgrade-recipes:4.23.0 ")
                .endsWith("-Drewrite.activeRecipes=org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
    }

    @Test
    void anLtsPatchReleaseUsesTheSpringBootLtsRecipe() throws IOException {
        releases.put("camel-spring-boot-upgrade-recipes", List.of("4.24.0"));
        // the versions.properties is in the Camel recipes, the recipe in the Spring Boot ones
        recipes("camel-upgrade-recipes", "4.24.0", "4.18.6", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe");
        recipes("camel-spring-boot-upgrade-recipes", "4.24.0", null,
                "org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe");

        MigrationTools.MigrationRecipesResult result
                = tools.camel_migration_recipes("spring-boot", "4.18.0", "4.18.6", "17", false, null);
        assertThat(result.mavenCommands()).singleElement().asString()
                .contains("rewrite-maven-plugin:run ")
                .contains("org.apache.camel.upgrade:camel-spring-boot-upgrade-recipes:4.24.0 ")
                .endsWith("-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelSpringBoot418LTSMigrationRecipe");
        assertThat(result.notes()).anyMatch(n -> n.contains("exactly Camel 4.18.6"));
    }

    @Test
    void otherTargetsUseTheRecipesOfTheMinorVersion() throws IOException {
        releases.put("camel-upgrade-recipes", List.of("4.24.0"));
        recipes("camel-upgrade-recipes", "4.24.0", "4.18.6", "org.apache.camel.upgrade.Camel418LTSMigrationRecipe");

        // not an LTS line, and the .0 of an LTS line, are not looked up
        for (String target : new String[] { "4.20.1", "4.18.0" }) {
            MigrationTools.MigrationRecipesResult result
                    = tools.camel_migration_recipes("main", "4.14.0", target, "17", null, null);
            assertThat(result.mavenCommands()).singleElement().asString()
                    .contains("org.apache.camel.upgrade:camel-upgrade-recipes:" + target.substring(0, 5) + "0 ")
                    .endsWith("-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelMigrationRecipe");
            assertThat(result.notes()).anyMatch(n -> n.contains("set the Camel version afterwards"));
        }
        assertThat(releaseLookups).isZero();

        // a patch release of an LTS line that no LTS recipe migrates to
        MigrationTools.MigrationRecipesResult result
                = tools.camel_migration_recipes("main", "4.14.0", "4.18.7", "17", null, null);
        assertThat(result.mavenCommands()).singleElement().asString()
                .contains("org.apache.camel.upgrade:camel-upgrade-recipes:4.18.0 ")
                .endsWith("-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelMigrationRecipe");
        assertThat(result.notes()).singleElement().asString().contains("set the Camel version afterwards");
        assertThat(releaseLookups).isOne();
    }

    @Test
    void anLtsPatchReleaseThatCannotBeLookedUpGetsTheRecipesOfTheMinorVersion() {
        releasesFailure = new DownloadException("Cannot resolve versions in https://user:secret@repo.example.com/maven2");

        MigrationTools.MigrationRecipesResult result
                = tools.camel_migration_recipes("main", "4.14.0", "4.18.6", "17", null, null);
        assertThat(result.mavenCommands()).singleElement().asString()
                .contains("org.apache.camel.upgrade:camel-upgrade-recipes:4.18.0 ")
                .endsWith("-Drewrite.activeRecipes=org.apache.camel.upgrade.CamelMigrationRecipe");
        assertThat(result.notes()).anyMatch(n -> n.contains("set the Camel version afterwards"))
                .anyMatch(n -> n.contains("cannot be looked up") && n.contains("camel update list"))
                .noneMatch(n -> n.contains("secret"));
    }

    // writes a jar of recipes: the LTS version of 4.18 in its versions.properties (none when null), and a recipe
    private void recipes(String artifactId, String version, String lts418, String recipe) throws IOException {
        Path jar = dir.resolve(artifactId + "-" + version + ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            if (lts418 != null) {
                out.putNextEntry(new ZipEntry("versions.properties"));
                out.write(("camel4.18.lts.version=" + lts418 + "\n").getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
            out.putNextEntry(new ZipEntry("META-INF/rewrite/lts.yaml"));
            out.write(("---\ntype: specs.openrewrite.org/v1beta/recipe\nname: " + recipe + "\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        jars.put(artifactId + ":" + version, jar);
    }

    // a downloader with the releases and jars of the test, and nothing else
    private MavenDependencyDownloader downloader() {
        return new MavenDependencyDownloader() {
            @Override
            public MavenArtifact downloadArtifact(String groupId, String artifactId, String version) {
                Path jar = jars.get(artifactId + ":" + version);
                return jar != null
                        ? new MavenArtifact(MavenGav.parseGav(groupId + ":" + artifactId + ":" + version), jar.toFile())
                        : null;
            }

            @Override
            public List<String> resolveAvailableVersions(String groupId, String artifactId, boolean fresh) {
                releaseLookups++;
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
}
