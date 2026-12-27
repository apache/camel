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
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.main.download.DownloadException;
import org.apache.camel.main.download.MavenDependencyDownloader;
import org.apache.camel.tooling.maven.MavenArtifact;
import org.apache.camel.tooling.maven.MavenResolutionException;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * The releases of the Camel upgrade recipes in the Maven repositories, and the patch releases of the LTS lines that
 * their LTS recipes update to. Shared by camel update run, which looks up the recipes of a version that is not a
 * release of the recipes, and camel update list, which lists them. The camel_migration_recipes tool of the Camel MCP
 * server looks up the LTS recipe of a patch release of an LTS line the same way.
 * <p>
 * The {@code versions.properties} at the root of the jar of the Camel recipes ({@code camel-upgrade-recipes}) has the
 * version each LTS recipe updates to, such as {@code camel4.18.lts.version=4.18.6} for
 * {@code Camel418LTSMigrationRecipe} (and {@code CamelSpringBoot418LTSMigrationRecipe} in the jar of the Spring Boot
 * recipes). A patch release of an LTS line is updated to with the LTS recipe of the newest release of the recipes that
 * updates to exactly this version.
 */
public final class RecipesReleases {

    private static final String GROUP_ID = CamelUpdate.RECIPES_GROUP_ID;

    /**
     * The first release of the recipes whose LTS recipes update to the version of their {@code versions.properties}:
     * the Spring Boot 4.18 LTS recipe of 4.21.0 and 4.22.0 updates the Camel Spring Boot BOM to 4.21.0 and 4.22.0.
     */
    static final String FIRST_LTS_RELEASE = "4.23.0";

    private static final String VERSIONS_PROPERTIES = "versions.properties";
    // how the downloader marks a repository that cannot be reached
    private static final String NOT_REACHABLE = " (not reachable)";
    private static final Pattern LTS_VERSION_KEY = Pattern.compile("camel(\\d+)\\.(\\d+)\\.lts\\.version");
    private static final Pattern LTS_LINE = Pattern.compile("^(\\d+)\\.(\\d+)\\.\\d+.*");

    /**
     * A patch release of an LTS line that an LTS recipe updates to.
     *
     * @param camelVersion   the Camel version the recipe updates to, such as 4.18.6
     * @param recipesVersion the release of the recipes with the recipe, such as 4.24.0
     * @param recipe         the name of the recipe, such as org.apache.camel.upgrade.Camel418LTSMigrationRecipe
     */
    public record LtsTarget(String camelVersion, String recipesVersion, String recipe) {
    }

    private final MavenDependencyDownloader downloader;
    private final String camelArtifactId;
    private final String runtimeArtifactId;
    private final boolean springBoot;
    private final boolean fresh;

    private List<String> releases;
    // by release: the LTS line (such as 4.18) and the version its recipe updates to
    private final Map<String, Map<String, String>> ltsVersions = new HashMap<>();
    // by release: the names of the recipes of the runtime
    private final Map<String, Set<String>> recipeNames = new HashMap<>();
    // the releases that cannot be read, and why
    private final Set<String> unreadable = new LinkedHashSet<>();
    // the repositories the releases cannot be listed from, by their scheme, host and port (camel update list reads
    // them while another thread may list the releases)
    private final Set<String> unlisted = Collections.synchronizedSet(new LinkedHashSet<>());
    // the LTS versions without a recipe for the runtime
    private final Set<String> notes = new LinkedHashSet<>();

    /**
     * @param downloader        the downloader of the releases and of their jars
     * @param camelArtifactId   the artifact of the Camel recipes, with the versions.properties
     * @param runtimeArtifactId the artifact of the recipes of the runtime: the Camel recipes, or the Spring Boot ones
     * @param springBoot        whether the runtime is Spring Boot
     * @param fresh             whether to look up the releases in the remote repositories again
     */
    public RecipesReleases(MavenDependencyDownloader downloader, String camelArtifactId, String runtimeArtifactId,
                           boolean springBoot, boolean fresh) {
        this.downloader = downloader;
        this.camelArtifactId = camelArtifactId;
        this.runtimeArtifactId = runtimeArtifactId;
        this.springBoot = springBoot;
        this.fresh = fresh;
    }

    /**
     * The releases of the recipes of the runtime, from all the configured repositories, newest first.
     *
     * @throws DownloadException when none of the repositories can be read (such as offline, without the list of the
     *                           releases in the local repository)
     */
    public List<String> releases() {
        if (releases == null) {
            List<String> versions;
            try {
                versions = downloader.resolveAvailableVersions(GROUP_ID, runtimeArtifactId, fresh);
            } catch (DownloadException e) {
                // the lookup fails when it fails in every repository, which the failure lists (without marking the
                // ones that cannot be reached): not the message of the exception, which has their URLs
                unlisted.addAll(repositories(e));
                throw e;
            }
            releases = versions.stream()
                    .filter(v -> !v.endsWith("-SNAPSHOT"))
                    .distinct()
                    .sorted(Comparator.comparing(ComparableVersion::new).reversed())
                    .toList();
        }
        return releases;
    }

    /**
     * The LTS recipe of the newest release of the recipes that updates to exactly this version, and whose jar for the
     * runtime has it.
     */
    public Optional<LtsTarget> find(String camelVersion) {
        Matcher m = LTS_LINE.matcher(camelVersion);
        if (!m.matches()) {
            return Optional.empty();
        }
        String line = m.group(1) + "." + m.group(2);
        // newest first: when no release matches, the camel-upgrade-recipes jar of every release from 4.23.0 on is
        // downloaded to read its versions.properties, a cost that grows by a jar per minor release (the jar of the
        // Spring Boot recipes is only downloaded for a release that matches)
        for (String release : ltsReleases()) {
            if (camelVersion.equals(ltsVersions(release).get(line))) {
                String recipe = recipeName(line);
                if (recipeNames(release).contains(recipe)) {
                    return Optional.of(new LtsTarget(camelVersion, release, recipe));
                }
                notes.add("the recipes " + release + " update Camel to " + camelVersion + ", but have no " + recipe);
            }
        }
        return Optional.empty();
    }

    /**
     * Every patch release that an LTS recipe updates to, once, with the newest release of the recipes that has the
     * recipe for the runtime, newest version first.
     */
    List<LtsTarget> targets() {
        Map<String, LtsTarget> answer = new LinkedHashMap<>();
        // every release from 4.23.0 on: its camel-upgrade-recipes jar is downloaded, and for Spring Boot the jar of the
        // Spring Boot recipes too, a cost that grows by a jar (two for Spring Boot) per minor release
        for (String release : ltsReleases()) {
            for (Map.Entry<String, String> e : ltsVersions(release).entrySet()) {
                String recipe = recipeName(e.getKey());
                if (!answer.containsKey(e.getValue()) && recipeNames(release).contains(recipe)) {
                    answer.put(e.getValue(), new LtsTarget(e.getValue(), release, recipe));
                }
            }
        }
        List<LtsTarget> list = new ArrayList<>(answer.values());
        list.sort(Comparator.comparing((LtsTarget t) -> new ComparableVersion(t.camelVersion())).reversed());
        return list;
    }

    /**
     * The releases of the recipes that cannot be read, such as a jar that cannot be downloaded: what their LTS recipes
     * update to is not known.
     */
    public Set<String> unreadable() {
        return unreadable;
    }

    /**
     * The LTS versions that a release of the recipes updates to, but without a recipe for the runtime.
     */
    public Set<String> notes() {
        return notes;
    }

    private List<String> ltsReleases() {
        ComparableVersion first = new ComparableVersion(FIRST_LTS_RELEASE);
        return releases().stream().filter(v -> new ComparableVersion(v).compareTo(first) >= 0).toList();
    }

    private String recipeName(String line) {
        String name = line.replace(".", "");
        return springBoot
                ? GROUP_ID + ".CamelSpringBoot" + name + "LTSMigrationRecipe"
                : GROUP_ID + ".Camel" + name + "LTSMigrationRecipe";
    }

    // the LTS line (such as 4.18) and the version its recipe updates to, in the versions.properties of the release
    private Map<String, String> ltsVersions(String release) {
        return ltsVersions.computeIfAbsent(release, r -> {
            Map<String, String> answer = new LinkedHashMap<>();
            Path jar = jar(camelArtifactId, r);
            if (jar != null) {
                Properties properties = versionsProperties(jar, r);
                for (String key : properties.stringPropertyNames()) {
                    Matcher m = LTS_VERSION_KEY.matcher(key);
                    Matcher v = LTS_LINE.matcher(properties.getProperty(key).trim());
                    // a version of the LTS line of the key, as camel update run looks it up: a value that was not
                    // filtered when the recipes were built is not a version
                    if (m.matches() && v.matches() && m.group(1).equals(v.group(1)) && m.group(2).equals(v.group(2))) {
                        answer.put(m.group(1) + "." + m.group(2), v.group());
                    }
                }
            }
            return answer;
        });
    }

    private Set<String> recipeNames(String release) {
        return recipeNames.computeIfAbsent(release, r -> {
            Path jar = jar(runtimeArtifactId, r);
            if (jar == null) {
                return Set.of();
            }
            try {
                return recipeNames(jar);
            } catch (IOException e) {
                unreadable.add("cannot read " + jar + ": " + e.getMessage());
                return Set.of();
            }
        });
    }

    /**
     * The names of the recipes in the jar: the {@code name} of each recipe of the yaml files in META-INF/rewrite.
     */
    static Set<String> recipeNames(Path jar) throws IOException {
        Set<String> answer = new HashSet<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = file.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.startsWith("META-INF/rewrite/") && (name.endsWith(".yaml") || name.endsWith(".yml"))) {
                    try (InputStream is = file.getInputStream(entry)) {
                        String content = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                        for (String l : content.split("\\R")) {
                            if (l.startsWith("name:")) {
                                answer.add(l.substring(5).trim());
                            }
                        }
                    }
                }
            }
        }
        return answer;
    }

    private Properties versionsProperties(Path jar, String release) {
        Properties properties = new Properties();
        try (JarFile file = new JarFile(jar.toFile())) {
            JarEntry entry = file.getJarEntry(VERSIONS_PROPERTIES);
            if (entry != null) {
                try (InputStream is = file.getInputStream(entry)) {
                    properties.load(is);
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            unreadable.add("cannot read the " + VERSIONS_PROPERTIES + " of the recipes " + release + ": " + e.getMessage());
        }
        return properties;
    }

    /**
     * The repositories that a failed download could not reach, by their scheme, host and port only: the user, password
     * and path of their URLs can have credentials.
     */
    public static List<String> unreachableRepositories(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof MavenResolutionException mre && mre.getRepositories() != null) {
                List<String> answer = new ArrayList<>();
                for (String repository : mre.getRepositories()) {
                    if (repository.endsWith(NOT_REACHABLE)) {
                        answer.add(safeUrl(repository.substring(0, repository.length() - NOT_REACHABLE.length())));
                    }
                }
                return answer;
            }
        }
        return List.of();
    }

    /**
     * The repositories the releases cannot be listed from, when they cannot be listed, by their scheme, host and port.
     */
    List<String> unlistedRepositories() {
        synchronized (unlisted) {
            return List.copyOf(unlisted);
        }
    }

    // the repositories of a failed download, by their scheme, host and port
    private static List<String> repositories(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof MavenResolutionException mre && mre.getRepositories() != null) {
                Set<String> answer = new LinkedHashSet<>();
                for (String repository : mre.getRepositories()) {
                    answer.add(safeUrl(repository.endsWith(NOT_REACHABLE)
                            ? repository.substring(0, repository.length() - NOT_REACHABLE.length()) : repository));
                }
                return List.copyOf(answer);
            }
        }
        return List.of();
    }

    /**
     * The scheme, host and port of a repository URL, without its user, password, path and query, which can have
     * credentials.
     */
    static String safeUrl(String url) {
        try {
            URI uri = new URI(url.trim());
            if (uri.getHost() != null) {
                return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() >= 0 ? ":" + uri.getPort() : "");
            }
        } catch (URISyntaxException e) {
            // not a URL
        }
        return "a Maven repository";
    }

    private Path jar(String artifactId, String version) {
        String gav = GROUP_ID + ":" + artifactId + ":" + version;
        try {
            MavenArtifact artifact = downloader.downloadArtifact(GROUP_ID, artifactId, version);
            if (artifact != null && artifact.getFile() != null) {
                return artifact.getFile().toPath();
            }
            unreadable.add("cannot find " + gav);
        } catch (DownloadException e) {
            // not the message of the exception, which lists the repository URLs
            List<String> unreachable = unreachableRepositories(e);
            unreadable.add("cannot download " + gav
                           + (unreachable.isEmpty() ? "" : " (cannot reach " + String.join(", ", unreachable) + ")"));
        }
        return null;
    }
}
