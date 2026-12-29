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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;
import org.apache.camel.dsl.jbang.core.commands.update.RecipesReleases;
import org.apache.camel.main.download.DownloadException;
import org.apache.camel.main.download.MavenDependencyDownloader;
import org.apache.camel.tooling.model.ReleaseModel;
import org.apache.camel.tooling.model.UpgradeGuideEntryModel;

/**
 * MCP Tools for Camel migration and upgrade workflows.
 * <p>
 * Provides the recipes and guide search steps of a migration, after camel_dependency_check has analyzed the pom.xml.
 * Each tool returns a {@code nextStep} hint that guides the LLM to the next action in the workflow. For migration
 * summaries, use {@code git diff --shortstat} directly.
 */
@McpSecured
@ApplicationScoped
public class MigrationTools {

    private static final String CAMEL_UPGRADE_RECIPES_ARTIFACT = "camel-upgrade-recipes";
    private static final String CAMEL_SPRING_BOOT_UPGRADE_RECIPES_ARTIFACT = "camel-spring-boot-upgrade-recipes";
    // the recipes of META-INF/rewrite/latest.yaml in each artifact of apache/camel-upgrade-recipes
    private static final String CAMEL_MIGRATION_RECIPE = "org.apache.camel.upgrade.CamelMigrationRecipe";
    private static final String CAMEL_SPRING_BOOT_MIGRATION_RECIPE
            = "org.apache.camel.upgrade.CamelSpringBootMigrationRecipe";
    private static final int SNIPPET_LINES = 30;
    // a patch release, such as 4.18.6: the LTS recipes update to a patch release of an LTS line
    private static final Pattern PATCH_RELEASE = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)");

    @Inject
    MigrationData migrationData;

    @Inject
    CatalogService catalogService;

    /**
     * Check the Java version and get the Maven commands to run the OpenRewrite migration recipes.
     */
    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    // for a patch release of an LTS line, it looks up the LTS recipes in the Maven repositories
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = true),
          description = "Get Maven commands to run Camel OpenRewrite migration recipes for upgrading between versions. "
                        + "Returns the exact Maven commands to execute on the project: camel-upgrade-recipes for "
                        + "Camel Main, camel-spring-boot-upgrade-recipes for Spring Boot, and the quarkus-maven-plugin "
                        + "update goal for Quarkus. "
                        + "For a patch release of an LTS line (e.g. 4.18.6), the LTS recipe that updates to exactly "
                        + "that release, as camel update run does, when the recipes have one. "
                        + "With javaVersion, also tells whether the target version runs on it (compatible, "
                        + "javaCompatibility; both absent when not checked, see warnings). "
                        + "Returns the relevant migration guide URLs. "
                        + "PREREQUISITE: The project MUST compile successfully ('mvn clean compile' must pass) "
                        + "BEFORE running the OpenRewrite recipes. If the project does not compile, fix the build "
                        + "errors first. OpenRewrite requires a compilable project to parse and transform the code.")
    public MigrationRecipesResult camel_migration_recipes(
            @ToolArg(description = ToolArgDocs.RUNTIME_REQUIRED) String runtime,
            @ToolArg(description = "Current Camel version (<major>.<minor>.<patch>)") String currentVersion,
            @ToolArg(description = "Target Camel version (<major>.<minor>.<patch>)") String targetVersion,
            @ToolArg(description = "Current Java version (e.g., 21, 25)", required = false) String javaVersion,
            @ToolArg(description = "If true, perform a dry run without making changes (default: true)",
                     required = false) Boolean dryRun,
            @ToolArg(description = "Quarkus only: the Quarkus platform version to update to (e.g. 3.27.1), the one "
                                   + "camel_version_list runtime=quarkus reports for the target Camel version. "
                                   + "Without it the update goes to the latest recommended Quarkus platform.",
                     required = false) String quarkusPlatformVersion) {

        if (runtime == null || runtime.isBlank()) {
            throw new ToolCallException("runtime is required", null);
        }
        if (currentVersion == null || currentVersion.isBlank()) {
            throw new ToolCallException("currentVersion is required", null);
        }
        if (targetVersion == null || targetVersion.isBlank()) {
            throw new ToolCallException("targetVersion is required", null);
        }

        boolean isDryRun = dryRun == null || dryRun;
        String runMode = isDryRun ? "dryRun" : "run";
        List<String> mavenCommands = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        String resolvedRuntime = runtime.toLowerCase().trim();

        if ("quarkus".equals(resolvedRuntime)) {
            // The quarkus-maven-plugin:update command internally uses OpenRewrite recipes
            // including Camel-specific recipes (e.g., io.quarkus.updates.camel.camel44.CamelQuarkusMigrationRecipe)
            // to handle both Quarkus platform and Camel Quarkus upgrades.
            // The plugin is versioned like the Quarkus platform, not like Camel; its update goal reads
            // platformVersion (or stream), rewriteDryRun and rewrite.
            String rewriteMode = isDryRun ? "-DrewriteDryRun=true" : "-Drewrite=true";
            if (quarkusPlatformVersion != null && !quarkusPlatformVersion.isBlank()) {
                String qv = quarkusPlatformVersion.trim();
                mavenCommands.add(String.format(
                        "mvn --no-transfer-progress io.quarkus.platform:quarkus-maven-plugin:%s:update "
                                                + "-DplatformVersion=%s %s",
                        qv, qv, rewriteMode));
            } else {
                mavenCommands.add(String.format(
                        "mvn -U --no-transfer-progress io.quarkus.platform:quarkus-maven-plugin:update %s",
                        rewriteMode));
                notes.add("No quarkusPlatformVersion was given, so the update goes to the latest recommended Quarkus "
                          + "platform, which may ship a newer Camel than " + targetVersion
                          + ". To stop at Camel " + targetVersion
                          + ", call camel_version_list with runtime=quarkus, take the Quarkus platform version of "
                          + "that Camel release and call this tool again with quarkusPlatformVersion.");
            }
            notes.add("The quarkus-maven-plugin:update command uses OpenRewrite under the hood. "
                      + "It automatically applies both Quarkus platform upgrade recipes and Camel Quarkus "
                      + "migration recipes (e.g., CamelQuarkusMigrationRecipe). "
                      + "Do NOT use the standalone camel-upgrade-recipes artifact for Camel Quarkus projects — "
                      + "the Quarkus update command already includes the appropriate Camel recipes.");
            notes.add("IMPORTANT: This command only works on existing Quarkus projects (version 2.13+). "
                      + "If migrating from a non-Quarkus runtime (WildFly, Karaf, WAR), "
                      + "you must first create a new Quarkus project using the archetype from "
                      + "camel_migration_wildfly_karaf, then run this update command.");
        } else {
            boolean springBoot = "spring-boot".equals(resolvedRuntime);
            String artifact = springBoot ? CAMEL_SPRING_BOOT_UPGRADE_RECIPES_ARTIFACT : CAMEL_UPGRADE_RECIPES_ARTIFACT;
            String target = targetVersion.trim();
            // a patch release of an LTS line: the LTS recipe that updates to exactly it, as camel update run finds it
            LtsRecipeLookup lts = isLtsPatchRelease(target) ? lookupLtsRecipe(target, springBoot) : null;
            if (lts != null && lts.target() != null) {
                RecipesReleases.LtsTarget t = lts.target();
                mavenCommands.add(recipesCommand(runMode, artifact, t.recipesVersion(), t.recipe()));
                notes.add("Camel " + target + " is a patch release of an LTS line: " + t.recipe() + " of " + artifact
                          + ":" + t.recipesVersion() + " migrates the project to exactly Camel " + target
                          + ", as 'camel update run " + target + "' does.");
            } else {
                String recipe = springBoot ? CAMEL_SPRING_BOOT_MIGRATION_RECIPE : CAMEL_MIGRATION_RECIPE;
                String recipesVersion = recipesVersion(targetVersion);
                mavenCommands.add(recipesCommand(runMode, artifact, recipesVersion, recipe));
                notes.add("The recipes are released once per Camel minor version (" + artifact + ":<major>.<minor>.0), "
                          + "and " + recipe + " of version " + recipesVersion + " migrates the project to Camel "
                          + recipesVersion + ". For a patch release, set the Camel version afterwards. If "
                          + recipesVersion + " is not published (there is no recipes release for every minor version), "
                          + "use the next published one, which migrates to its own version, or LATEST for the newest.");
                if (lts != null && lts.problem() != null) {
                    notes.add(lts.problem());
                }
            }
        }

        // Java version check, from the JDK versions of the target release
        List<String> warnings = new ArrayList<>();
        List<String> javaUpgradeSuggestions = new ArrayList<>();
        JavaCompatibility javaCompatibility = null;
        // LATEST, which the recipes accept, is taken as the newest release the catalog knows
        boolean latest = "LATEST".equalsIgnoreCase(targetVersion.strip());
        String targetRelease = latest ? CamelReleases.latest(catalogService.getDefaultCatalog()) : targetVersion;
        // 0 for a version that is not a number, such as the ${java.version} a pom.xml may have
        int javaVer = javaVersion != null && !javaVersion.isBlank() ? CamelReleases.javaVersion(javaVersion) : 0;
        if (javaVer <= 0) {
            warnings.add("Java compatibility was not checked: pass javaVersion as a number"
                         + (javaVersion != null && !javaVersion.isBlank() ? ", not " + javaVersion : "") + ".");
        } else {
            JavaRequirement requirement = javaRequirement(targetRelease);
            if (latest) {
                notes.add("The Java version was checked against Camel " + targetRelease
                          + ", the newest release this catalog knows; LATEST may be newer.");
            }
            if (requirement == null) {
                warnings.add("The catalog has no release data for Camel " + targetVersion
                             + ": check its Java requirement with camel_version_list.");
            } else {
                boolean javaCompatible = javaVer >= requirement.minimum();
                javaCompatibility = new JavaCompatibility(
                        javaVersion, String.valueOf(requirement.minimum()), requirement.supported(), javaCompatible);
                if (!javaCompatible) {
                    String suggestion = requirement.describe(targetRelease) + " The project uses Java " + javaVersion + ".";
                    if (requirement.minimum() == 17 && !"quarkus".equals(resolvedRuntime)) {
                        suggestion += " The Camel recipes include org.apache.camel.upgrade.UpgradeToJava17.";
                    }
                    javaUpgradeSuggestions.add(suggestion);
                }
            }
        }

        int currentMajor = parseMajorVersion(currentVersion);
        int targetMajor = parseMajorVersion(targetRelease);
        if (currentMajor == 0 || targetMajor == 0) {
            warnings.add((currentMajor == 0 ? currentVersion : targetVersion)
                         + " is not a version number: the migration guides of this version jump are unknown.");
        } else if (currentMajor != targetMajor) {
            warnings.add("This is a major version upgrade (" + currentMajor + ".x → " + targetMajor
                         + ".x). Review the migration guides for component renames, "
                         + "discontinued components, and API changes.");
        }

        // null when not checked: neither compatible nor incompatible
        Boolean compatible = javaCompatibility != null ? javaCompatibility.compatible() : null;
        String nextStep = "Verify the project compiles with 'mvn clean compile' before and after running the recipes.";
        if (compatible == null) {
            nextStep = "Check that the project's Java version runs the target release (see warnings). " + nextStep;
        } else if (!compatible) {
            nextStep = "Upgrade the Java version first (see javaUpgradeSuggestions). " + nextStep;
        }

        return new MigrationRecipesResult(
                resolvedRuntime, currentVersion, targetVersion, compatible, javaCompatibility,
                mavenCommands, javaUpgradeSuggestions, warnings, notes, guideUrls(currentMajor, targetMajor),
                isDryRun, nextStep);
    }

    /**
     * Search migration guides for a specific term, optionally scoped to the versions being migrated between.
     */
    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Search Camel migration and upgrade guides for a specific term or component name. "
                        + "Each result is one topic entry of a release (e.g. 'Upgrading Camel <major>.<minor> to <major>.<minor> / camel-cxf') "
                        + "with the lines around the best match, version info and URL. From Camel 4.1 on, also with the "
                        + "components, the kind, the impact and the releases that have the change (backports included). "
                        + "Pass currentVersion/targetVersion to search only the changes that upgrade brings, "
                        + "with the 2.x to 3.0 and 3.x to 4.0 migration guides ranked higher. "
                        + "Results are ranked by relevance with typo tolerance; generic words such as camel, "
                        + "migration or upgrade are ignored, and no results are returned when nothing is relevant. "
                        + "Use this instead of web search when looking up migration-related changes, "
                        + "removed components, API renames, or breaking changes.")
    public GuideSearchResult camel_migration_guide_search(
            @ToolArg(description = "Search query — component name, API class, method, or keyword "
                                   + "(e.g., direct-vm, getOut, camel-http4, cxf servlet, camel-mail subject header)") String query,
            @ToolArg(description = "Maximum number of results to return (default: 3)", required = false) Integer limit,
            @ToolArg(description = "Current Camel version, migrating from (<major>.<minor> or <major>.<minor>.<patch>). "
                                   + "Changes this version already has are omitted.",
                     required = false) String currentVersion,
            @ToolArg(description = "Target Camel version, migrating to (<major>.<minor> or <major>.<minor>.<patch>). "
                                   + "Changes of later releases are omitted; without a patch number, the newest "
                                   + "patch release is meant.",
                     required = false) String targetVersion) {

        if (query == null || query.isBlank()) {
            throw new ToolCallException("query is required", null);
        }

        int maxResults = limit != null && limit > 0 ? limit : 3;
        List<MigrationData.SearchHit> hits;
        try {
            hits = migrationData.search(query, currentVersion, targetVersion, maxResults);
        } catch (IllegalArgumentException e) {
            throw new ToolCallException(e.getMessage(), e);
        }

        List<GuideSnippet> snippets = new ArrayList<>();
        for (MigrationData.SearchHit hit : hits) {
            MigrationData.GuideSection section = hit.section();
            UpgradeGuideEntryModel entry = section.entry();
            snippets.add(new GuideSnippet(
                    section.guide(), section.version(), section.sectionTitle(),
                    entry != null ? entry.getComponents() : null,
                    entry != null ? entry.getKind() : null,
                    entry != null ? entry.getImpact() : null,
                    migrationData.releases(section),
                    migrationData.snippet(hit, SNIPPET_LINES), section.url()));
        }

        String nextStep;
        if (snippets.isEmpty()) {
            nextStep = "No migration guide entry is relevant to this query. Rephrase it with a component name, "
                       + "option or API class (e.g. camel-cxf, getOut), widen or drop currentVersion/targetVersion, "
                       + "or ask camel_catalog_doc for the component's current documentation.";
        } else {
            nextStep = "Call camel_migration_guide_search again for other terms, or call camel_migration_recipes.";
        }

        return new GuideSearchResult(query, snippets.size(), snippets, nextStep);
    }

    // Helpers

    /**
     * The Maven command that runs the recipes. The recipes README runs the plugin without a version (with -U), so Maven
     * resolves its latest release.
     */
    private static String recipesCommand(String runMode, String artifact, String recipesVersion, String recipe) {
        return String.format(
                "mvn -U --no-transfer-progress org.openrewrite.maven:rewrite-maven-plugin:%s "
                             + "-Drewrite.recipeArtifactCoordinates=org.apache.camel.upgrade:%s:%s "
                             + "-Drewrite.activeRecipes=%s",
                runMode, artifact, recipesVersion, recipe);
    }

    /**
     * Whether the version is a patch release (not the .0) of a line that the catalog has as LTS: only then the LTS
     * recipes are looked up, which downloads from the Maven repositories.
     */
    private boolean isLtsPatchRelease(String version) {
        Matcher m = PATCH_RELEASE.matcher(version);
        if (!m.matches() || Integer.parseInt(m.group(3)) == 0) {
            return false;
        }
        ReleaseModel release = CamelReleases.forVersion(catalogService.getDefaultCatalog(), version);
        return release != null && "lts".equalsIgnoreCase(release.getKind());
    }

    /**
     * The LTS recipe that updates to exactly this patch release of an LTS line, looked up as camel update run does: in
     * the versions.properties of the releases of the Camel upgrade recipes, from the Maven repositories.
     *
     * @param  camelVersion the patch release, such as 4.18.6
     * @param  springBoot   whether the recipe is for Spring Boot
     * @return              the recipe, or why it is not known when it cannot be looked up
     */
    private LtsRecipeLookup lookupLtsRecipe(String camelVersion, boolean springBoot) {
        String unknown = "so whether an LTS recipe migrates to exactly Camel " + camelVersion + " is not known: "
                         + "'camel update run " + camelVersion + "' uses it when there is one, and 'camel update list' "
                         + "lists the LTS releases the recipes migrate to.";
        MavenDependencyDownloader downloader = createDownloader();
        try {
            downloader.start();
            // the Camel recipes have the versions.properties, also for Spring Boot; the releases are listed from the
            // repositories each time, as camel update run does, as a new release may update to the version
            RecipesReleases releases = new RecipesReleases(
                    downloader, CAMEL_UPGRADE_RECIPES_ARTIFACT,
                    springBoot ? CAMEL_SPRING_BOOT_UPGRADE_RECIPES_ARTIFACT : CAMEL_UPGRADE_RECIPES_ARTIFACT,
                    springBoot, true);
            Optional<RecipesReleases.LtsTarget> target = releases.find(camelVersion);
            if (target.isPresent()) {
                return new LtsRecipeLookup(target.get(), null);
            }
            if (!releases.unreadable().isEmpty()) {
                return new LtsRecipeLookup(null, "Some releases of the Camel upgrade recipes cannot be read, " + unknown);
            }
            return new LtsRecipeLookup(null, null);
        } catch (DownloadException e) {
            // not the message of the exception, which lists the repository URLs: they can have credentials
            List<String> unreachable = RecipesReleases.unreachableRepositories(e);
            return new LtsRecipeLookup(
                    null, "The releases of the Camel upgrade recipes cannot be looked up"
                          + (unreachable.isEmpty()
                                  ? "" : " (these Maven repositories cannot be reached: " + String.join(", ", unreachable)
                                         + ")")
                          + ", " + unknown);
        } catch (RuntimeException e) {
            return new LtsRecipeLookup(null, "The releases of the Camel upgrade recipes cannot be looked up, " + unknown);
        } finally {
            downloader.stop();
        }
    }

    /**
     * The downloader of the releases of the recipes and of their jars, with the default Maven repositories, as camel
     * update run has it without --repos.
     */
    MavenDependencyDownloader createDownloader() {
        return new MavenDependencyDownloader();
    }

    /**
     * @param target  the LTS recipe that updates to the version, or null when there is none or it is not known
     * @param problem why it is not known, or null
     */
    private record LtsRecipeLookup(RecipesReleases.LtsTarget target, String problem) {
    }

    /** The migration guides of the jump between the two major versions. */
    private List<String> guideUrls(int currentMajor, int targetMajor) {
        List<String> guides = new ArrayList<>();
        guides.add("migration-and-upgrade");
        if (currentMajor == 0 || targetMajor == 0) {
            // the jump is unknown
        } else if (currentMajor != targetMajor) {
            if (currentMajor <= 2 && targetMajor >= 3) {
                guides.add("camel-3-migration");
            }
            if (currentMajor <= 3 && targetMajor >= 4) {
                guides.add("camel-4-migration");
            }
        } else if (targetMajor == 3) {
            guides.add("camel-3x-upgrade");
        } else if (targetMajor >= 4) {
            guides.add("camel-4x-upgrade");
        }
        return guides.stream()
                .map(name -> migrationData.getMigrationGuide(name).url())
                .toList();
    }

    private int parseMajorVersion(String version) {
        if (version == null) {
            return 0;
        }
        try {
            return Integer.parseInt(version.split("\\.")[0]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * The camel-upgrade-recipes version for a target Camel version: the recipes are released per minor version.
     */
    static String recipesVersion(String targetVersion) {
        String[] parts = targetVersion.trim().split("[.-]");
        if (parts.length >= 2 && isNumber(parts[0]) && isNumber(parts[1])) {
            return parts[0] + "." + parts[1] + ".0";
        }
        return targetVersion.trim();
    }

    private static boolean isNumber(String s) {
        return !s.isEmpty() && s.chars().allMatch(Character::isDigit);
    }

    /**
     * The Java versions the target Camel version supports, from the catalog's release data, or null when the catalog
     * does not know the version.
     */
    private JavaRequirement javaRequirement(String targetVersion) {
        ReleaseModel release = CamelReleases.forVersion(catalogService.getDefaultCatalog(), targetVersion);
        List<Integer> jdks = CamelReleases.jdks(release);
        if (jdks.isEmpty()) {
            return null;
        }
        return new JavaRequirement(
                release.getVersion(), jdks.get(0),
                jdks.stream().map(String::valueOf).collect(Collectors.joining(", ")));
    }

    /**
     * @param release   the release whose data was used (the target itself, or the release of the same line)
     * @param minimum   the oldest supported Java version
     * @param supported the supported Java versions, e.g. "17, 21, 25"
     */
    private record JavaRequirement(String release, int minimum, String supported) {

        String describe(String targetVersion) {
            String source = release.equals(targetVersion.trim()) ? "" : " (as Camel " + release + ")";
            return "Camel " + targetVersion.trim() + source + " requires Java " + minimum + "+ (supported: "
                   + supported + ").";
        }
    }

    // Result records

    /**
     * @param requiredVersion   the oldest Java version the target Camel version supports
     * @param supportedVersions the Java versions the target Camel version supports, e.g. "17, 21, 25"
     */
    public record JavaCompatibility(
            String currentVersion,
            String requiredVersion,
            String supportedVersions,
            boolean compatible) {
    }

    public record MigrationRecipesResult(
            String runtime,
            String currentVersion,
            String targetVersion,
            Boolean compatible,
            JavaCompatibility javaCompatibility,
            List<String> mavenCommands,
            List<String> javaUpgradeSuggestions,
            List<String> warnings,
            List<String> notes,
            List<String> migrationGuideUrls,
            boolean dryRun,
            String nextStep) {
    }

    public record GuideSearchResult(
            String query,
            int resultCount,
            List<GuideSnippet> results,
            String nextStep) {
    }

    /**
     * @param components the Maven artifact ids the entry is about; this and the next three are null for the guides
     *                   before 4.1
     * @param kind       change, deprecation or removal
     * @param impact     breaking, behavior, deprecation or info
     * @param releases   the releases that bring the change, backports included
     */
    public record GuideSnippet(
            String guide,
            String version,
            String sectionTitle,
            List<String> components,
            String kind,
            String impact,
            List<String> releases,
            String snippet,
            String url) {
    }
}
