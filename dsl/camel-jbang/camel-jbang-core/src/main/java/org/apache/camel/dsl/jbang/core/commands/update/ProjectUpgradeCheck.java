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
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.ai.ProjectArtifacts;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeData;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.dsl.jbang.run.RunProfileProperties;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.tooling.maven.MavenDownloader;
import org.apache.camel.tooling.maven.MavenGav;

/**
 * What an upgrade of the project in a directory to another Camel version brings: the check of
 * {@code camel update check}, also for the MCP server. It reads the pom.xml or application.properties and the route
 * files of the project, and changes nothing.
 */
public final class ProjectUpgradeCheck {

    private static final Pattern VERSION = Pattern.compile("\\d+\\.\\d+(?:\\.\\d+\\S*)?");

    /** Loads the catalog of a Camel version. */
    @FunctionalInterface
    public interface CatalogSource {
        CamelCatalog load(String version) throws Exception;
    }

    /** The Camel version in use, and where it is found, such as {@code property camel.version in pom.xml}. */
    public record InUse(String version, String where) {
    }

    /**
     * The report, and a warning when it may not have all the changes, or null.
     */
    public record Result(UpgradeReport report, String warning) {
    }

    private final Path projectDir;
    private final Path pom;
    private final String cliVersion;
    private final CatalogSource catalogs;
    private final CamelCatalog catalog = new DefaultCamelCatalog(true);
    private final UpgradeData data = UpgradeData.of(catalog);
    private final Set<String> dependencies;
    private final InUse inUse;

    /**
     * @param projectDir the directory of the project
     * @param cliVersion the Camel version of the Camel CLI, which its catalog is of; may be null
     * @param poms       finds a pom in the Maven repositories (null when they do not have it), for a project whose own
     *                   files do not have the Camel version, such as a Camel Quarkus project
     * @param catalogs   loads the catalog of a version that the catalog of the Camel CLI does not know
     */
    public ProjectUpgradeCheck(
                               Path projectDir, String cliVersion, Function<MavenGav, Path> poms,
                               CatalogSource catalogs) throws Exception {
        this.projectDir = projectDir;
        this.pom = projectDir.resolve("pom.xml");
        this.cliVersion = cliVersion != null && !cliVersion.isBlank() ? cliVersion.trim() : null;
        this.catalogs = catalogs;
        if (hasPom()) {
            ProjectCamelVersion.Project project = ProjectCamelVersion.read(pom, poms);
            this.dependencies = project.dependencies();
            this.inUse = project.version().map(f -> new InUse(f.version(), f.where())).orElse(null);
        } else {
            this.dependencies = Set.of();
            this.inUse = fromProperties();
        }
    }

    /** Finds the poms with the downloader, which is only created when one is needed. */
    public static Function<MavenGav, Path> poms(Supplier<MavenDownloader> downloader) {
        return gav -> {
            try {
                return downloader.get().resolveArtifact(gav).getFile().toPath();
            } catch (RuntimeException e) {
                // not in the repositories, or they cannot be reached
                return null;
            }
        };
    }

    /** Whether the value is a Camel version, or a major.minor line, such as 4.22. */
    public static boolean isVersion(String value) {
        return value != null && VERSION.matcher(value.trim()).matches();
    }

    public boolean hasPom() {
        return Files.isRegularFile(pom);
    }

    /** The Camel version in use, or empty when the project does not have it. */
    public Optional<InUse> versionInUse() {
        return Optional.ofNullable(inUse);
    }

    /** The runtime of a Maven project: main, spring-boot or quarkus. */
    public String runtime() {
        if (dependencies.stream().anyMatch(d -> d.startsWith("org.apache.camel.quarkus:"))) {
            return "quarkus";
        }
        return dependencies.stream().anyMatch(d -> d.startsWith("org.apache.camel.springboot:")) ? "spring-boot" : "main";
    }

    /** The releases, the advisories and the upgrade guides that the Camel CLI knows. */
    public UpgradeData data() {
        return data;
    }

    /** The version, or the newest known release of the line when it is one, such as 4.22. */
    public String release(String version) {
        String v = version.trim();
        if (v.chars().filter(c -> c == '.').count() != 1) {
            return v;
        }
        return data.releases().stream().map(r -> r.getVersion())
                .filter(r -> Versions.isStable(r) && v.equals(Versions.lineOf(r)))
                .max(Versions::compare).orElse(v + ".0");
    }

    /**
     * The report of the upgrade.
     *
     * @param  from      the Camel version in use
     * @param  to        the version to upgrade to
     * @param  today     the date to compare the end of life of a release with
     * @throws Exception when the catalog of the version cannot be loaded
     */
    public Result report(String from, String to, LocalDate today) throws Exception {
        Set<String> artifacts = new TreeSet<>(ProjectArtifacts.of(projectDir, catalog));
        dependencies.forEach(d -> artifacts.add(ProjectArtifacts.artifactOf(d)));

        CamelCatalog target = catalog;
        UpgradeData all = data;
        String warning = null;
        if (!isKnown(to)) {
            // released after this Camel CLI: only its own catalog knows its changes
            target = catalogs.load(to);
            UpgradeData newer = UpgradeData.of(target);
            if (newer.entries().isEmpty()) {
                warning = "The catalog of Camel " + to + " has no upgrade guides: changes that are newer than this Camel"
                          + " CLI are not listed";
            }
            all = newer.with(data);
        }
        return new Result(UpgradeReport.of(from, to, artifacts, target, all, today), warning);
    }

    /** Whether the catalog of the Camel CLI has the changes of the version: its own one, and the releases before. */
    private boolean isKnown(String to) {
        return cliVersion != null && to.equals(cliVersion.replace("-SNAPSHOT", ""))
                || data.releases().stream().anyMatch(r -> to.equals(r.getVersion()));
    }

    private InUse fromProperties() throws Exception {
        Properties properties = RunProfileProperties.load(projectDir, null, "dev", new HashSet<>(), p -> {
        });
        if (properties != null) {
            for (String key : List.of(CamelJBangConstants.CAMEL_VERSION, "camel.jbang.camelVersion")) {
                String value = properties.getProperty(key);
                if (isVersion(value)) {
                    return new InUse(value.trim(), key + " in application.properties");
                }
            }
        }
        return null;
    }
}
