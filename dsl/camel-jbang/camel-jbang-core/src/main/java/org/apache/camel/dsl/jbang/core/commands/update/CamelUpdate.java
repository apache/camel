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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.core.common.RuntimeType;
import org.apache.camel.main.download.DownloadException;
import org.apache.camel.main.download.MavenDependencyDownloader;
import org.apache.camel.tooling.maven.MavenArtifact;
import org.apache.maven.artifact.versioning.ComparableVersion;

public final class CamelUpdate implements Update {

    static final String RECIPES_GROUP_ID = "org.apache.camel.upgrade";
    // the Camel recipes, with the versions.properties of the recipes release
    static final String CAMEL_RECIPES_ARTIFACT_ID = "camel-upgrade-recipes";
    // the Camel Spring Boot recipes, which depend on the Camel recipes of the same version
    static final String SPRING_BOOT_RECIPES_ARTIFACT_ID = "camel-spring-boot-upgrade-recipes";
    // the entry of versions.properties with the version of the rewrite-maven-plugin that runs the recipes (from 4.25.0)
    static final String REWRITE_MAVEN_PLUGIN_VERSION_PROPERTY = "rewrite-maven-plugin.version";

    /*
     * The rewrite-maven-plugin versions of the recipes releases without the entry (before 4.25.0), from running each
     * release from 4.8.0 to 4.24.0 with both versions on sample projects: 4.9.0 fails with 6.46.1, 4.22.0 to 4.24.0
     * fail with 6.0.4, the others have the same result with both. Each release gets the version nearer to the
     * rewrite-maven-plugin of its rewrite-recipe-bom: 6.0.4 before 4.18.0, 6.46.1 from 4.18.0.
     */
    static final String LEGACY_REWRITE_MAVEN_PLUGIN_VERSION = "6.0.4";
    static final String RECENT_REWRITE_MAVEN_PLUGIN_VERSION = "6.46.1";
    static final String FIRST_RECIPES_FOR_RECENT_REWRITE_MAVEN_PLUGIN = "4.18.0";

    // a version, not an unfiltered placeholder
    private static final Pattern PLUGIN_VERSION = Pattern.compile("[0-9][0-9A-Za-z._-]*");

    private CamelUpdateMixin updateMixin;
    private MavenDependencyDownloader downloader;

    public CamelUpdate(CamelUpdateMixin updateMixin, MavenDependencyDownloader downloader) {
        this.updateMixin = updateMixin;
        this.downloader = downloader;
    }

    /**
     * Resolves the recipes that update the project to the requested version: downloads the jar of the recipes and reads
     * the recipes to run from it. The Maven command is built from the result.
     */
    public ResolvedRecipes resolve() throws CamelUpdateException {
        String artifactId = getArtifactCoordinates();
        String version = updateMixin.version;
        MavenArtifact recipes = downloadRecipes(artifactId, version);
        // the version of the jar when the requested version is LATEST or RELEASE
        String recipesVersion = isVersionSelector(version) && recipes.getGav().getVersion() != null
                ? recipes.getGav().getVersion() : version;
        Path jar = recipes.getFile().toPath();
        return new ResolvedRecipes(
                version, RECIPES_GROUP_ID + ":" + artifactId + ":" + recipesVersion, jar, activeRecipes(jar),
                rewriteMavenPluginVersion(artifactId, recipesVersion, jar));
    }

    /**
     * Whether a version selects a version from the repository metadata: LATEST or RELEASE (the downloader does not
     * resolve version ranges).
     */
    private static boolean isVersionSelector(String version) {
        return "LATEST".equals(version) || "RELEASE".equals(version);
    }

    /**
     * The version of the rewrite-maven-plugin that runs the recipes: {@code --openRewriteVersion} when set, otherwise
     * the {@value #REWRITE_MAVEN_PLUGIN_VERSION_PROPERTY} entry of the {@code versions.properties} of the recipes (from
     * 4.25.0), otherwise the version known to run the recipes release. The Camel Spring Boot recipes have no
     * {@code versions.properties}: the entry is read from the Camel recipes of the same version, which they depend on.
     * Custom recipes are read when they have the file.
     *
     * @param artifactId     the artifact of the recipes
     * @param recipesVersion the version of the recipes
     * @param jar            the jar of the recipes
     */
    String rewriteMavenPluginVersion(String artifactId, String recipesVersion, Path jar) throws CamelUpdateException {
        if (updateMixin.openRewriteVersion != null && !updateMixin.openRewriteVersion.isBlank()) {
            return updateMixin.openRewriteVersion;
        }
        String declared = declaredRewriteMavenPluginVersion(jar);
        if (declared == null && SPRING_BOOT_RECIPES_ARTIFACT_ID.equals(artifactId)) {
            MavenArtifact camelRecipes;
            try {
                camelRecipes = downloadRecipes(CAMEL_RECIPES_ARTIFACT_ID, recipesVersion);
            } catch (DownloadException e) {
                // not the message of the exception, which lists the repository URLs
                throw new CamelUpdateException(
                        "Cannot download the Camel upgrade recipes " + RECIPES_GROUP_ID + ":" + CAMEL_RECIPES_ARTIFACT_ID
                                               + ":" + recipesVersion + ", which the Camel Spring Boot upgrade recipes need",
                        e);
            }
            declared = declaredRewriteMavenPluginVersion(camelRecipes.getFile().toPath());
        }
        return declared != null ? declared : compatibleRewriteMavenPluginVersion(recipesVersion);
    }

    /**
     * The {@value #REWRITE_MAVEN_PLUGIN_VERSION_PROPERTY} entry of the {@code versions.properties} of a jar of recipes,
     * or null when it has none.
     */
    static String declaredRewriteMavenPluginVersion(Path jar) throws CamelUpdateException {
        try (FileSystem fileSystem = FileSystems.newFileSystem(jar, (ClassLoader) null)) {
            Path file = fileSystem.getPath("/versions.properties");
            if (!Files.isRegularFile(file)) {
                return null;
            }
            Properties properties = new Properties();
            try (InputStream is = Files.newInputStream(file)) {
                properties.load(is);
            }
            String version = properties.getProperty(REWRITE_MAVEN_PLUGIN_VERSION_PROPERTY, "").trim();
            return PLUGIN_VERSION.matcher(version).matches() ? version : null;
        } catch (IOException | IllegalArgumentException e) {
            throw new CamelUpdateException(
                    "Cannot read the versions.properties of the Camel upgrade recipes " + jar + ": " + e.getMessage(), e);
        }
    }

    /**
     * The rewrite-maven-plugin version known to run a recipes release without the
     * {@value #REWRITE_MAVEN_PLUGIN_VERSION_PROPERTY} entry.
     */
    static String compatibleRewriteMavenPluginVersion(String recipesVersion) {
        ComparableVersion version = new ComparableVersion(recipesVersion);
        if (version.compareTo(new ComparableVersion(FIRST_RECIPES_FOR_RECENT_REWRITE_MAVEN_PLUGIN)) < 0) {
            return LEGACY_REWRITE_MAVEN_PLUGIN_VERSION;
        }
        return RECENT_REWRITE_MAVEN_PLUGIN_VERSION;
    }

    /**
     * Downloads the jar of the recipes.
     */
    private MavenArtifact downloadRecipes(String artifactId, String version) throws CamelUpdateException {
        MavenArtifact mavenArtifact = downloader.downloadArtifact(RECIPES_GROUP_ID, artifactId, version);
        if (mavenArtifact == null) {
            throw new CamelUpdateException(
                    "Cannot find the Camel upgrade recipes " + RECIPES_GROUP_ID + ":" + artifactId + ":" + version);
        }
        return mavenArtifact;
    }

    /**
     * Downloads the jar containing the recipes and extracts the names of the recipes to be used in the maven command.
     */
    public List<String> activeRecipes() throws CamelUpdateException {
        return activeRecipes(downloadRecipes(getArtifactCoordinates(), updateMixin.version).getFile().toPath());
    }

    /**
     * The recipes to run in the jar of the recipes: the recipe of {@code latest.yaml}, which contains all the recipes
     * of the update up to the version of the jar, otherwise the Camel recipe of each file.
     */
    private List<String> activeRecipes(Path jar) throws CamelUpdateException {
        List<Recipe> recipes;
        try {
            recipes = getRecipesInJar(jar);
        } catch (IOException ex) {
            throw new CamelUpdateException(ex);
        }

        List<String> activeRecipes = new ArrayList<>();
        for (Recipe recipe : recipes) {
            // The recipe named latest.yaml contains all the recipe for the update up to the selected version
            if (recipe.name().contains("latest")) {
                activeRecipes.clear();
                recipe.recipeName().ifPresent(name -> activeRecipes.add(name));
                break;
            }

            recipe.recipeName().ifPresent(name -> activeRecipes.add(name));
        }

        return activeRecipes;
    }

    private List<Recipe> getRecipesInJar(Path jar) throws IOException {
        List<Recipe> recipes = new ArrayList<>();

        try (FileSystem fileSystem = FileSystems.newFileSystem(jar, (ClassLoader) null)) {
            Path recipePath = fileSystem.getPath("META-INF", "rewrite");
            if (Files.exists(recipePath)) {
                try (Stream<Path> walk = Files.walk(recipePath)) {
                    walk.filter(p -> p.toString().endsWith(".yaml"))
                            .forEach(p -> {
                                try {
                                    recipes.add(new Recipe(
                                            p.getFileName().toString(),
                                            Files.readString(p)));
                                } catch (IOException e) {
                                    throw new UncheckedIOException(e);
                                }
                            });
                }
            }
        }
        return recipes;
    }

    @Override
    public String debug() {
        String result = "--no-transfer-progress";
        if (updateMixin.debug) {
            result = "-X";
        }

        return result;
    }

    @Override
    public String runMode() {
        String task = "run";
        if (updateMixin.dryRun) {
            task = "dryRun";
        }

        return task;
    }

    @Override
    public List<String> command() throws CamelUpdateException {
        ResolvedRecipes resolved = resolve();

        List<String> commands = new ArrayList<>();
        commands.add(mvnProgramCall());
        commands.add(debug());
        commands.add("org.openrewrite.maven:rewrite-maven-plugin:" + resolved.rewriteMavenPluginVersion() + ":"
                     + runMode());

        List<String> coordinates = new ArrayList<>();
        coordinates.add(resolved.recipeArtifactCoordinates());
        if (updateMixin.extraRecipeArtifactCoordinates != null && !updateMixin.extraRecipeArtifactCoordinates.isEmpty()) {
            coordinates.addAll(updateMixin.extraRecipeArtifactCoordinates);
        }
        commands.add("-Drewrite.recipeArtifactCoordinates=" + String.join(",", coordinates));

        List<String> recipes = new ArrayList<>(resolved.activeRecipes());
        if (updateMixin.extraActiveRecipes != null && !updateMixin.extraActiveRecipes.isEmpty()) {
            recipes.addAll(updateMixin.extraActiveRecipes);
        }
        commands.add("-Drewrite.activeRecipes=" + String.join(",", recipes));

        return commands;
    }

    public String getArtifactCoordinates() {
        return updateMixin.runtime == RuntimeType.springBoot
                ? updateMixin.camelSpringBootArtifactCoordinates : updateMixin.camelArtifactCoordinates;
    }

    record Recipe(String name, String content) {

        /**
         * Retrieves the name of the recipe if it is a Camel upgrade recipe.
         *
         * @return an Optional containing the recipe name if it is a Camel upgrade recipe, otherwise empty
         */
        public Optional<String> recipeName() {
            return Arrays.stream(content().split(System.lineSeparator()))
                    .filter(l -> l.startsWith("name") && l.contains("org.apache.camel.upgrade"))
                    .map(l -> l.substring(l.indexOf("org.apache.camel.upgrade")))
                    .findFirst();
        }
    }
}
