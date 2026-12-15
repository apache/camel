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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;

import com.github.freva.asciitable.AsciiTable;
import com.github.freva.asciitable.Column;
import com.github.freva.asciitable.HorizontalAlign;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CamelTableColumns;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.TerminalWidthHelper;
import org.apache.camel.dsl.jbang.core.model.UpdateListDTO;
import org.apache.camel.dsl.jbang.run.common.MavenProjectHelper;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.main.download.DownloadException;
import org.apache.camel.main.download.MavenDependencyDownloader;
import org.apache.camel.tooling.maven.MavenArtifact;
import org.apache.camel.util.json.Jsoner;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.apache.maven.model.Model;

/**
 * A command-line tool for listing available update versions for Apache Camel and its runtime variants.
 *
 * <p>
 * The command supports listing versions in both human-readable ASCII table format and JSON format. It downloads version
 * information from Maven repositories and presents available upgrade paths for different Camel runtime variants.
 * </p>
 *
 * <p>
 * Command usage: list [--repos=<repos>] [--json]
 * </p>
 *
 * <h3>Features:</h3>
 * <ul>
 * <li>Lists available update versions for Plain Camel, Camel Spring Boot, and Camel Quarkus</li>
 * <li>Supports additional Maven repositories for dependency resolution</li>
 * <li>Provides output in both ASCII table and JSON formats</li>
 * <li>Includes runtime version information and upgrade descriptions</li>
 * </ul>
 *
 * <h3>Command Options:</h3>
 * <ul>
 * <li>--repos: Specifies additional Maven repositories for downloading dependencies (comma-separated)</li>
 * <li>--json: Outputs the version information in JSON format</li>
 * </ul>
 *
 * <h3>Version Support:</h3>
 * <ul>
 * <li>Plain Camel: Supports versions from 4.8.0 onwards</li>
 * <li>Spring Boot: Supports versions from 4.8.0 onwards</li>
 * <li>Quarkus: Supports versions from 4.4.0 onwards with recipes from 1.0.22</li>
 * </ul>
 *
 * @see org.apache.camel.dsl.jbang.core.commands.CamelCommand
 * @see org.apache.camel.dsl.jbang.core.commands.CamelJBangMain
 */
@CommandDefinition(name = "list", description = "List available update versions for Camel and its runtime variants",
                   generateHelp = true, sortOptions = true,
                   footer = {
                           "Examples:",
                           "  camel update list" })
public class UpdateList extends CamelCommand {

    @Option(name = "repo", aliases = { "repos" },
            description = "Additional maven repositories for download on-demand (Use commas to separate multiple repositories)")
    String repos;

    @Option(name = "json", hasValue = false, description = "Output in JSON Format")
    boolean jsonOutput;

    @Option(name = "use-cache", hasValue = false, description = "Use Maven cache")
    boolean useCache;

    private static final String CAMEL_UPGRADE_ARTIFACTID = "camel-upgrade-recipes";
    private static final String CAMEL_SB_UPGRADE_ARTIFACTID = "camel-spring-boot-upgrade-recipes";
    private static final String FIRST_RECIPE_VERSION = "4.8.0";
    private static final String QUARKUS_FIRST_RECIPE_VERSION = "1.0.22";
    private static final String QUARKUS_FIRST_UPDATABLE_VERSION = "4.4.0";

    @Override
    public Integer doCall() throws Exception {
        List<Row> rows = new ArrayList<>();
        // the releases of the recipes that cannot be read
        Set<String> unreadable = new LinkedHashSet<>();
        try (MavenDependencyDownloader downloader = createDownloader()) {
            downloader.setRepositories(repos);
            downloader.setFresh(!useCache);
            downloader.start();

            // the releases of the recipes from all the repositories, for the releases and for the LTS releases
            RecipesReleases camelReleases = new RecipesReleases(
                    downloader, CAMEL_UPGRADE_ARTIFACTID, CAMEL_UPGRADE_ARTIFACTID, false, !useCache);
            RecipesReleases springBootReleases = new RecipesReleases(
                    downloader, CAMEL_UPGRADE_ARTIFACTID, CAMEL_SB_UPGRADE_ARTIFACTID, true, !useCache);
            RecipeVersions recipesVersions;
            try {
                recipesVersions = collectRecipesVersions(downloader, camelReleases, springBootReleases);
            } catch (ExecutionException e) {
                if (e.getCause() instanceof DownloadException de) {
                    // not the message of the exception, which lists the repository URLs: they can have credentials
                    Set<String> unlisted = new LinkedHashSet<>(camelReleases.unlistedRepositories());
                    unlisted.addAll(springBootReleases.unlistedRepositories());
                    List<String> unreachable = RecipesReleases.unreachableRepositories(de);
                    String message = "Cannot list the releases of the Camel upgrade recipes"
                                     + (!unlisted.isEmpty()
                                             ? " (the releases cannot be listed from these Maven repositories: "
                                               + String.join(", ", unlisted) + ")"
                                             : unreachable.isEmpty()
                                                     ? ""
                                             : " (these Maven repositories cannot be reached: "
                                               + String.join(", ", unreachable) + ")");
                    // a failure without the exception, whose message has the repository URLs (--json prints it as JSON)
                    throw CliException.failure(message);
                }
                throw e;
            }

            // Convert recipes versions into Rows for table and json visualization
            recipesVersions.plainCamelRecipesVersion()
                    .forEach(l -> rows
                            .add(new Row(
                                    l[0], RuntimeType.main.runtime(), "",
                                    "Migrates Camel 4 application to Camel " + l[0], l[0])));
            recipesVersions.camelSpringBootRecipesVersion().forEach(l -> {

                // the Spring Boot version of the release, also when not in the repository the Camel Spring Boot versions
                // were listed from, such as a release of the recipes in Maven Central with --repos
                String springBootVersion = exactSpringBootVersion(downloader, recipesVersions, l[0]);

                // There may be Camel recipes releases that do not follow Camel Spring Boot micro version, for example
                // upgrade recipes 4.12.1 was released, but only Camel 4.12.0 is released, in this case,
                // consider the major.minor only
                String majorMinorVersion = VersionHelper.getMajorMinorVersion(l[0]);
                if (springBootVersion == null && !l[0].equals(majorMinorVersion + ".0")) {
                    // the first release of the minor release, such as Camel Spring Boot 4.14.0 for the recipes 4.14.0.1,
                    // rather than a later patch release that a repository lists
                    springBootVersion = exactSpringBootVersion(downloader, recipesVersions, majorMinorVersion + ".0");
                }
                if (springBootVersion == null) {
                    String camelSpringBootVersion
                            = recipesVersions.sbVersions().stream()
                                    .filter(v -> {
                                        // Handle micro Camel Upgrade Recipes versions like 4.14.0.1
                                        String actualMajorMinorVersion = VersionHelper.getMajorMinorVersion(v[0]);
                                        return actualMajorMinorVersion.equals(majorMinorVersion);
                                    })
                                    .map(v -> v[0])
                                    // not listed, such as with --repo: the first release of the minor release
                                    .findFirst()
                                    .orElse(majorMinorVersion + ".0");
                    springBootVersion = springBootVersion(downloader, recipesVersions, camelSpringBootVersion);
                }

                rows.add(new Row(
                        l[0], RuntimeType.springBoot.runtime(), springBootVersion,
                        "Migrates Camel Spring Boot 4 application to Camel Spring Boot " + l[0], l[0]));
            });
            ltsRows(downloader, recipesVersions, camelReleases, springBootReleases, rows);
            unreadable.addAll(camelReleases.unreadable());
            unreadable.addAll(springBootReleases.unreadable());
            // Translate quarkus versions to Camel
            recipesVersions.camelQuarkusRecipesVersions();
            recipesVersions.quarkusUpdateRecipes().forEach(l -> {
                List<String[]> runtimeVersions = recipesVersions.qVersions().stream()
                        .filter(v -> v[1].equals(l.version()) || v[1].startsWith(l.version() + "."))
                        .collect(Collectors.toList());
                if (!runtimeVersions.isEmpty()) {
                    runtimeVersions.sort(Comparator.comparing(o -> new ComparableVersion(o[1])));
                    String[] runtimeVersion = runtimeVersions.get(runtimeVersions.size() - 1);
                    // Quarkus may release patches independently, therefore, we do not know the real micro version
                    String quarkusVersion = runtimeVersion[1];
                    quarkusVersion = quarkusVersion.substring(0, quarkusVersion.lastIndexOf('.')) + ".x";

                    rows.add(new Row(
                            runtimeVersion[0], RuntimeType.quarkus.runtime(), quarkusVersion, l.description(), null));
                }
            });
        }

        rows.sort(Comparator.comparing(Row::version).reversed()
                .thenComparing(Row::runtime));

        if (jsonOutput) {
            printer().println(
                    Jsoner.serialize(
                            rows.stream()
                                    .map(row -> new UpdateListDTO(
                                            row.version.toString(), row.runtime, row.runtimeVersion, row.description,
                                            row.recipesVersion))
                                    .map(UpdateListDTO::toMap)
                                    .collect(Collectors.toList())));
        } else {
            // Size the DESCRIPTION column to fill the terminal: measure the actual rendered width of the
            // other columns so the remainder handed to the last column is exact (see CamelTableColumns).
            int versionW = CamelTableColumns.measure("VERSION", Integer.MAX_VALUE, rows, r -> r.version().toString());
            int runtimeW = CamelTableColumns.measure("RUNTIME", Integer.MAX_VALUE, rows, r -> r.runtime());
            int runtimeVersionW
                    = CamelTableColumns.measure("RUNTIME VERSION", Integer.MAX_VALUE, rows, r -> r.runtimeVersion());
            int overhead = TerminalWidthHelper.noBorderOverhead(4);
            int descWidth
                    = CamelTableColumns.lastColumnWidth(terminalWidth(), overhead, versionW, runtimeW, runtimeVersionW);
            printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, rows, Arrays.asList(
                    new Column().header("VERSION").dataAlign(HorizontalAlign.LEFT)
                            .with(r -> r.version().toString()),
                    new Column().header("RUNTIME")
                            .dataAlign(HorizontalAlign.LEFT).with(r -> r.runtime()),
                    new Column().header("RUNTIME VERSION")
                            .dataAlign(HorizontalAlign.LEFT).with(r -> r.runtimeVersion()),
                    CamelTableColumns.lastText("DESCRIPTION", descWidth).with(r -> r.description()))));
        }

        if (!unreadable.isEmpty()) {
            printer().printWarn("Some LTS releases may be missing, as some releases of the Camel upgrade recipes"
                                + " cannot be read: " + String.join("; ", unreadable));
        }

        return 0;
    }

    /**
     * The downloader of the versions and of the recipes.
     */
    protected MavenDependencyDownloader createDownloader() {
        return new MavenDependencyDownloader();
    }

    /**
     * The patch releases of the LTS lines that the LTS recipes update to, as camel update run finds them: one row for
     * each version and runtime, with the newest release of the recipes that has the LTS recipe of the runtime (there is
     * no Spring Boot recipe for some LTS lines).
     */
    private void ltsRows(
            MavenDependencyDownloader downloader, RecipeVersions recipesVersions, RecipesReleases camelReleases,
            RecipesReleases springBootReleases, List<Row> rows) {
        for (RecipesReleases.LtsTarget t : camelReleases.targets()) {
            addIfAbsent(rows, new Row(
                    t.camelVersion(), RuntimeType.main.runtime(), "",
                    "Migrates Camel 4 application to Camel " + t.camelVersion() + " LTS (with the recipes "
                                                                      + t.recipesVersion() + ")",
                    t.recipesVersion()));
        }
        for (RecipesReleases.LtsTarget t : springBootReleases.targets()) {
            addIfAbsent(rows, new Row(
                    t.camelVersion(), RuntimeType.springBoot.runtime(),
                    springBootVersion(downloader, recipesVersions, t.camelVersion()),
                    "Migrates Camel Spring Boot 4 application to Camel Spring Boot " + t.camelVersion()
                                                                                      + " LTS (with the recipes "
                                                                                      + t.recipesVersion() + ")",
                    t.recipesVersion()));
        }
    }

    // a version is listed once for each runtime: as a release of the recipes, else as an LTS release
    private static void addIfAbsent(List<Row> rows, Row row) {
        if (rows.stream().noneMatch(r -> r.version().equals(row.version()) && r.runtime().equals(row.runtime()))) {
            rows.add(row);
        }
    }

    // the Spring Boot version of a Camel Spring Boot release
    private String springBootVersion(MavenDependencyDownloader downloader, RecipeVersions recipesVersions, String version) {
        String answer = exactSpringBootVersion(downloader, recipesVersions, version);
        return answer != null ? answer : "N/A";
    }

    /**
     * The Spring Boot version of a Camel release: from the list of the Camel Spring Boot releases, otherwise from the
     * pom that declares it (camel-parent from 4.15.0, the Camel Spring Boot one before), or null.
     */
    private String exactSpringBootVersion(
            MavenDependencyDownloader downloader, RecipeVersions recipesVersions, String version) {
        String answer = recipesVersions.sbVersions().stream()
                .filter(v -> v[0].equals(version) && v[1] != null)
                .map(v -> v[1])
                .findFirst().orElse(null);
        if (answer == null) {
            boolean camelParent = VersionHelper.isGE(version, "4.15.0");
            try {
                // only the pom, from the repositories of the downloader
                MavenArtifact pom = downloader.downloadArtifact(
                        camelParent ? "org.apache.camel" : "org.apache.camel.springboot",
                        (camelParent ? "camel-parent" : "spring-boot") + ":pom", version);
                if (pom != null && pom.getFile() != null) {
                    Model model = MavenProjectHelper.loadMavenModel(pom.getFile().toPath());
                    answer = model != null ? model.getProperties().getProperty("spring-boot-version") : null;
                }
            } catch (Exception e) {
                // not found
            }
        }
        return answer;
    }

    /**
     * Download camel, camel-spring-boot and quarkus upgrade-recipes dependencies and collect existing versions
     *
     * @param  downloader
     * @return
     * @throws ExecutionException
     * @throws InterruptedException
     */
    private RecipeVersions collectRecipesVersions(
            MavenDependencyDownloader downloader, RecipesReleases camelReleases, RecipesReleases springBootReleases)
            throws ExecutionException, InterruptedException {
        CompletableFuture<List<String[]>> plainCamelRecipesVersionFuture
                = CompletableFuture.supplyAsync(() -> recipesVersions(camelReleases));

        final List<String[]> sbVersions = new ArrayList<>();
        CompletableFuture<List<String[]>> camelSpringBootRecipesVersionFuture = CompletableFuture.supplyAsync(() -> {
            List<String[]> camelSpringBootRecipesVersion = recipesVersions(springBootReleases);
            if (!camelSpringBootRecipesVersion.isEmpty()) {
                // 4.8.0 is the first version with update recipes
                try {
                    sbVersions.addAll(
                            downloader.resolveAvailableVersions(
                                    "org.apache.camel.springboot",
                                    "camel-spring-boot",
                                    FIRST_RECIPE_VERSION,
                                    repos));
                } catch (DownloadException e) {
                    // the Spring Boot version of each release is looked up on its own
                }
            }

            return camelSpringBootRecipesVersion;
        });

        final Set<QuarkusUpdates> quarkusUpdateRecipes = new LinkedHashSet<>();
        CompletableFuture<List<String[]>> camelQuarkusRecipesVersionsFuture = CompletableFuture
                .supplyAsync(() -> {
                    List<String[]> camelQuarkusRecipesVersions = downloader.resolveAvailableVersions(
                            "io.quarkus",
                            "quarkus-update-recipes",
                            QUARKUS_FIRST_RECIPE_VERSION,
                            repos);

                    for (String[] camelQuarkusRecipeVersion : camelQuarkusRecipesVersions) {
                        String version = camelQuarkusRecipeVersion[0];
                        MavenArtifact artifact = downloader.downloadArtifact("io.quarkus",
                                "quarkus-update-recipes",
                                version);

                        try {
                            quarkusUpdateRecipes.addAll(getCamelQuarkusRecipesInJar(artifact.getFile()));
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    }

                    return camelQuarkusRecipesVersions;
                });

        CompletableFuture<List<String[]>> qVersionsFuture
                = CompletableFuture.supplyAsync(() -> downloader.resolveAvailableVersions(
                        "org.apache.camel.quarkus",
                        "camel-quarkus-catalog",
                        QUARKUS_FIRST_UPDATABLE_VERSION,
                        repos));

        return new RecipeVersions(
                plainCamelRecipesVersionFuture.get(),
                sbVersions,
                camelSpringBootRecipesVersionFuture.get(),
                quarkusUpdateRecipes,
                camelQuarkusRecipesVersionsFuture.get(),
                qVersionsFuture.get());
    }

    // the releases of the recipes from all the repositories (as camel update run looks them up), oldest first
    private static List<String[]> recipesVersions(RecipesReleases releases) {
        ComparableVersion first = new ComparableVersion(FIRST_RECIPE_VERSION);
        List<String> versions = releases.releases();
        List<String[]> answer = new ArrayList<>();
        for (int i = versions.size() - 1; i >= 0; i--) {
            if (new ComparableVersion(versions.get(i)).compareTo(first) >= 0) {
                answer.add(new String[] { versions.get(i), null });
            }
        }
        return answer;
    }

    record RecipeVersions(List<String[]> plainCamelRecipesVersion,
            List<String[]> sbVersions,
            List<String[]> camelSpringBootRecipesVersion,
            Set<QuarkusUpdates> quarkusUpdateRecipes,
            List<String[]> camelQuarkusRecipesVersions,
            List<String[]> qVersions) {
    }

    /**
     * A row of the list.
     *
     * @param recipesVersion the release of the Camel upgrade recipes that updates to the version, or null (Quarkus)
     */
    record Row(ComparableVersion version, String runtime, String runtimeVersion, String description, String recipesVersion) {
        public Row(String version, String runtime, String runtimeVersion, String description, String recipesVersion) {
            this(new ComparableVersion(version), runtime, runtimeVersion, description, recipesVersion);
        }
    }

    record QuarkusUpdates(String version, String description) {
    }

    /**
     * Extracts Camel Quarkus recipe information from a JAR file.
     *
     * @param  jar         The JAR file containing Quarkus update recipes
     * @return             Collection of QuarkusUpdates containing version and description information
     * @throws IOException if an error occurs while reading the JAR file
     */
    private Collection<QuarkusUpdates> getCamelQuarkusRecipesInJar(File jar) throws IOException {
        List<QuarkusUpdates> quarkusUpdateRecipes = new ArrayList<>();
        try (JarFile jarFile = new JarFile(jar)) {
            Enumeration<JarEntry> e = jarFile.entries();
            while (e.hasMoreElements()) {
                JarEntry jarEntry = e.nextElement();
                String name = jarEntry.getName();
                if (name.contains("quarkus-updates/org.apache.camel.quarkus/camel-quarkus/")
                        && name.endsWith(".yaml")
                        /* Quarkus specific, maybe in the future can be removed */
                        && !name.contains("alpha")) {

                    String content = new String(
                            jarFile.getInputStream(jarEntry).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    String description = Arrays.stream(content.split("\\R"))
                            .filter(l -> l.startsWith("description"))
                            .map(l -> l.substring(l.indexOf(":") + 1).trim())
                            .findFirst().orElse("");
                    // cleanup ugly ` in description
                    description = description.replace("`", "");

                    quarkusUpdateRecipes.add(new QuarkusUpdates(
                            name.substring(name.lastIndexOf("/") + 1, name.indexOf(".yaml")),
                            description));
                }
            }

            return quarkusUpdateRecipes;
        }
    }

}
