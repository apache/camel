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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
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

    // the major and minor version, such as 4.18 of 4.18.6
    private static final Pattern LINE = Pattern.compile("^(\\d+\\.\\d+)\\.");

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
        MavenArtifact recipes;
        try {
            recipes = downloadRecipes(artifactId, version);
        } catch (CamelUpdateException | DownloadException e) {
            if (isVersionSelector(version)) {
                // LATEST and RELEASE are releases of the recipes, which cannot be downloaded
                throw e;
            }
            // not a release of the recipes: the LTS recipes of a later release may update to it
            return resolveLtsRecipe(artifactId, version, e);
        }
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
    static boolean isVersionSelector(String version) {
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
     * The recipes of a version that is not a release of the recipes, such as a patch release of an LTS line: the LTS
     * recipe of the newest release of the recipes that updates to exactly this version.
     *
     * @param notFound why the recipes of the version cannot be downloaded
     */
    private ResolvedRecipes resolveLtsRecipe(String artifactId, String version, Exception notFound)
            throws CamelUpdateException {
        // the releases are listed from the repositories each time, as new ones may update to the version (or to it
        // with more fixes), unless nothing is downloaded
        RecipesReleases releases = releases(artifactId, updateMixin.mavenResolver.download());
        String gav = RECIPES_GROUP_ID + ":" + artifactId + ":" + version;
        // the repositories that cannot be reached (not the messages of the exceptions, which list the repository URLs)
        List<String> unreachable = RecipesReleases.unreachableRepositories(notFound);
        List<String> available;
        try {
            available = releases.releases();
        } catch (DownloadException e) {
            if (!updateMixin.mavenResolver.download()) {
                throw new CamelUpdateException(
                        "Cannot find the Camel upgrade recipes " + gav + " in the local Maven repository, and the releases"
                                               + " of the recipes are not known there either: run without --download=false"
                                               + " to download them",
                        e);
            }
            // the repositories the releases cannot be listed from, otherwise the ones the download cannot reach
            List<String> unlisted = releases.unlistedRepositories();
            throw new CamelUpdateException(
                    "Cannot download the Camel upgrade recipes " + gav + ", and the releases of the recipes cannot be"
                                           + " looked up either"
                                           + (unlisted.isEmpty()
                                                   ? unreachableMessage(unreachable, List.of())
                                                   : " (the releases cannot be listed from these Maven repositories: "
                                                     + String.join(", ", unlisted) + ")"),
                    e);
        }
        if (available.isEmpty() && notFound instanceof DownloadException) {
            // no repository listed a release, such as when the repositories cannot be reached
            throw new CamelUpdateException(
                    "Cannot download the Camel upgrade recipes " + gav + ", and no release of the recipes can be listed"
                                           + " either" + unreachableMessage(unreachable, List.of()),
                    notFound);
        }
        if (available.contains(version)) {
            // a release of the recipes, which cannot be downloaded
            if (!updateMixin.mavenResolver.download()) {
                throw new CamelUpdateException(
                        "Cannot find the Camel upgrade recipes " + gav + " in the local Maven repository: run without"
                                               + " --download=false to download them",
                        notFound);
            }
            if (notFound instanceof DownloadException de) {
                throw de;
            }
            throw (CamelUpdateException) notFound;
        }

        Optional<RecipesReleases.LtsTarget> lts = releases.find(version);
        if (lts.isEmpty()) {
            throw new CamelUpdateException(noRecipesMessage(version, available, releases, unreachable));
        }
        String recipesVersion = lts.get().recipesVersion();
        Path jar = downloadRecipes(artifactId, recipesVersion).getFile().toPath();
        // the rewrite-maven-plugin version of the recipes release that runs, not of the version to update to
        return new ResolvedRecipes(
                version, RECIPES_GROUP_ID + ":" + artifactId + ":" + recipesVersion, jar, List.of(lts.get().recipe()),
                rewriteMavenPluginVersion(artifactId, recipesVersion, jar));
    }

    /**
     * The releases of the recipes of the runtime, with the LTS releases they update to: the ones of the Camel recipes
     * that run (Camel Main), or that the Camel Spring Boot recipes depend on (Spring Boot).
     */
    private RecipesReleases releases(String artifactId, boolean fresh) {
        boolean springBoot = updateMixin.runtime == RuntimeType.springBoot;
        return new RecipesReleases(
                downloader, springBoot ? CAMEL_RECIPES_ARTIFACT_ID : updateMixin.camelArtifactCoordinates, artifactId,
                springBoot, fresh);
    }

    // the repositories that cannot be reached, by their scheme, host and port, or empty
    private static String unreachableMessage(List<String> unreachable, List<String> more) {
        Set<String> all = new LinkedHashSet<>(unreachable);
        all.addAll(more);
        return all.isEmpty() ? "" : " (these Maven repositories cannot be reached: " + String.join(", ", all) + ")";
    }

    private String noRecipesMessage(
            String version, List<String> available, RecipesReleases releases, List<String> unreachable) {
        List<String> lts = releases.targets().stream().map(RecipesReleases.LtsTarget::camelVersion).toList();
        String recipes = "Camel upgrade recipes" + (updateMixin.runtime == RuntimeType.springBoot ? " for Spring Boot" : "");
        StringBuilder sb = new StringBuilder();
        boolean incomplete = !releases.unreadable().isEmpty() || !unreachable.isEmpty();
        if (incomplete) {
            // not known: the release that updates to the version may be one of them, or in a repository not looked at
            List<String> why = new ArrayList<>();
            if (!unreachable.isEmpty()) {
                why.add("these Maven repositories cannot be reached: " + String.join(", ", unreachable));
            }
            if (!releases.unreadable().isEmpty()) {
                why.add("some releases of the recipes cannot be read: " + String.join("; ", releases.unreadable()));
            }
            sb.append("Cannot find out whether ").append(recipes).append(" update to Camel ").append(version)
                    .append(", as ").append(String.join(", and ", why)).append(".");
        } else {
            sb.append("There are no ").append(recipes).append(" that update to Camel ").append(version).append(".");
        }
        if (!available.isEmpty() || !lts.isEmpty()) {
            sb.append(" The versions to update to are the releases of the recipes (")
                    .append(available.isEmpty() ? "none" : String.join(", ", available))
                    .append(") and the LTS releases that their LTS recipes update to (")
                    .append(lts.isEmpty() ? "none" : String.join(", ", lts))
                    .append("): camel update list shows them.");
        } else {
            sb.append(" No release of the recipes was found.");
        }
        if (!incomplete && isNewerThanAll(version, available, lts)) {
            sb.append(" The recipes that update to a new Camel release come with a later release of the Camel upgrade"
                      + " recipes.");
        }
        if (!releases.notes().isEmpty()) {
            sb.append(" Note: ").append(String.join("; ", releases.notes())).append(".");
        }
        if (!updateMixin.mavenResolver.download()) {
            sb.append(" With --download=false, only the recipes in the local Maven repository are looked at.");
        }
        return sb.toString();
    }

    // whether the version is newer than all the releases of the recipes, or than all the LTS releases of its line
    private static boolean isNewerThanAll(String version, List<String> available, List<String> lts) {
        ComparableVersion v = new ComparableVersion(version);
        if (!available.isEmpty() && available.stream().allMatch(r -> v.compareTo(new ComparableVersion(r)) > 0)) {
            return true;
        }
        Matcher m = LINE.matcher(version);
        if (m.find()) {
            String prefix = m.group(1) + ".";
            List<String> sameLine = lts.stream().filter(t -> t.startsWith(prefix)).toList();
            return !sameLine.isEmpty() && sameLine.stream().allMatch(t -> v.compareTo(new ComparableVersion(t)) > 0);
        }
        return false;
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
     * The names of the recipes that the Maven command runs: the ones of the release of the recipes, or the LTS recipe
     * of a later release for a patch release of an LTS line. The list can be changed, as before.
     */
    public List<String> activeRecipes() throws CamelUpdateException {
        return new ArrayList<>(resolve().activeRecipes());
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
        return command(resolve());
    }

    /**
     * The Maven command that runs the recipes.
     *
     * @param resolved the recipes, from {@link #resolve()}
     */
    List<String> command(ResolvedRecipes resolved) {

        List<String> commands = new ArrayList<>(mvnProgramCall());
        commands.add(debug());
        if (!updateMixin.mavenResolver.download()) {
            // nothing is downloaded: Maven runs with what the local Maven repository has
            commands.add("--offline");
        }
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
            return Arrays.stream(content().split("\\R"))
                    .filter(l -> l.startsWith("name") && l.contains("org.apache.camel.upgrade"))
                    .map(l -> l.substring(l.indexOf("org.apache.camel.upgrade")))
                    .findFirst();
        }
    }
}
