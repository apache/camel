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
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.catalog.cve.VulnerabilitySource;
import org.apache.camel.dsl.jbang.core.commands.ai.ProjectArtifacts;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeCves;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeData;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeLibraries;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.dsl.jbang.run.RunProfileProperties;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.dsl.jbang.run.common.QuarkusHelper;
import org.apache.camel.dsl.jbang.run.common.QuarkusHelper.QuarkusPlatformBom;
import org.apache.camel.dsl.jbang.run.common.QuarkusPlatform;
import org.apache.camel.tooling.maven.MavenDownloader;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.model.ComponentModel;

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
     * The report, a warning when it may not have all the changes, or null, and the data it is made from.
     */
    public record Result(UpgradeReport report, String warning, UpgradeData data) {
    }

    /**
     * Where the libraries of the Camel releases and their vulnerabilities come from.
     *
     * @param downloader      the Maven repositories
     * @param vulnerabilities the known vulnerabilities, such as those of OSV.dev
     * @param platforms       the newest Quarkus platform with a Camel version, or of its major.minor line, or null
     */
    public record Sources(
            MavenDownloader downloader, VulnerabilitySource vulnerabilities,
            Function<String, QuarkusPlatformBom> platforms) {

        /** With the Quarkus platforms of the Quarkus Extension Registry. */
        public Sources(MavenDownloader downloader, VulnerabilitySource vulnerabilities) {
            this(downloader, vulnerabilities, version -> QuarkusHelper.findQuarkusPlatformBom(version,
                    downloader::resolveArtifact, true, QuarkusPlatform.extensionRegistryBaseUri(null), false));
        }
    }

    private final Path projectDir;
    private final Path pom;
    private final String cliVersion;
    private final CatalogSource catalogs;
    private final CamelCatalog catalog = new DefaultCamelCatalog(true);
    private final UpgradeData data = UpgradeData.of(catalog);
    private final Set<String> dependencies;
    // the libraries that the project gives a version itself, and what can manage the version of others
    private final Set<String> libraries;
    private final Map<String, String> managedBy;
    // of a project without a pom.xml, or the runtime of some components
    private final Properties properties;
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
            this.libraries = project.libraries();
            this.managedBy = project.managedBy();
            this.properties = null;
            this.inUse = project.version().map(f -> new InUse(f.version(), f.where())).orElse(null);
        } else {
            this.properties = RunProfileProperties.load(projectDir, null, "dev", new HashSet<>(), p -> {
            });
            this.dependencies = Set.of();
            this.libraries = declaredLibraries();
            this.managedBy = declaredRuntime();
            this.inUse = fromProperties();
        }
    }

    /**
     * For some components, without a project.
     *
     * @param components the names or the artifacts of the components, such as kafka or camel-kafka
     * @param cliVersion the Camel version of the Camel CLI, which its catalog is of; may be null
     * @param catalogs   loads the catalog of a version that the catalog of the Camel CLI does not know
     */
    public ProjectUpgradeCheck(Collection<String> components, String cliVersion, CatalogSource catalogs) {
        this(components, "main", null, cliVersion, catalogs);
    }

    /**
     * For some components on a runtime, without a project, such as those of a running integration.
     *
     * @param components     the names or the artifacts of the components, such as kafka or camel-kafka
     * @param runtime        main, spring-boot or quarkus
     * @param runtimeVersion the version of Spring Boot or of the Quarkus platform in use, or null when not known
     * @param cliVersion     the Camel version of the Camel CLI, which its catalog is of; may be null
     * @param catalogs       loads the catalog of a version that the catalog of the Camel CLI does not know
     */
    public ProjectUpgradeCheck(
                               Collection<String> components, String runtime, String runtimeVersion, String cliVersion,
                               CatalogSource catalogs) {
        this.projectDir = null;
        this.pom = null;
        this.cliVersion = cliVersion != null && !cliVersion.isBlank() ? cliVersion.trim() : null;
        this.catalogs = catalogs;
        this.dependencies = new HashSet<>();
        for (String name : components) {
            ComponentModel model = catalog.componentModel(name);
            this.dependencies.add("org.apache.camel:" + (model != null
                    ? model.getArtifactId() : name.startsWith("camel-") ? name : "camel-" + name));
        }
        this.libraries = Set.of();
        this.properties = new Properties();
        this.properties.setProperty(CamelJBangConstants.RUNTIME, runtime);
        if (runtimeVersion != null && !"main".equals(runtime)) {
            this.properties.setProperty("quarkus".equals(runtime)
                    ? CamelJBangConstants.QUARKUS_VERSION : CamelJBangConstants.SPRING_BOOT_VERSION,
                    runtimeVersion);
        }
        this.managedBy = declaredRuntime();
        this.inUse = null;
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
        return pom != null && Files.isRegularFile(pom);
    }

    /** The Camel version in use, or empty when the project does not have it. */
    public Optional<InUse> versionInUse() {
        return Optional.ofNullable(inUse);
    }

    /** The runtime of the project: main, spring-boot or quarkus. */
    public String runtime() {
        String runtime = properties != null ? properties.getProperty(CamelJBangConstants.RUNTIME) : null;
        if (runtime != null && !runtime.isBlank()) {
            return runtime.trim();
        }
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
     * The version, or the first known release of the line when it is one, such as 4.18: with a version in use that is
     * not known better, the fixes in the later releases of the line are not left out.
     */
    public String firstRelease(String version) {
        String v = version.trim();
        if (v.chars().filter(c -> c == '.').count() != 1) {
            return v;
        }
        return data.releases().stream().map(r -> r.getVersion())
                .filter(r -> Versions.isStable(r) && v.equals(Versions.lineOf(r)))
                .min(Versions::compare).orElse(v + ".0");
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
        Set<String> artifacts = new TreeSet<>();
        if (projectDir != null) {
            artifacts.addAll(ProjectArtifacts.of(projectDir, catalog));
        }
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
        return new Result(UpgradeReport.of(from, to, artifacts, target, all, today), warning, all);
    }

    /**
     * What the upgrade changes in the third-party libraries that the Camel components of the project bring. This reads
     * the POMs of both Camel versions from the Maven repositories, and looks up the vulnerabilities of the libraries.
     *
     * @param  report  the report of the upgrade
     * @param  sources where the libraries and the known vulnerabilities come from
     * @return         the comparison, or why the libraries cannot be compared
     */
    public UpgradeLibraries libraries(UpgradeReport report, Sources sources) {
        if (report.from().equals(report.to())) {
            return UpgradeLibraries.skipped("The project uses Camel " + report.to() + " already: camel dependency audit"
                                            + " checks the libraries it uses");
        }
        try {
            return UpgradeLibraries.of(report.from(), report.to(), report.artifacts(), libraries, otherBoms(),
                    new RuntimeLibraries(runtime(), report.from(), dependencies, managedBy, sources), catalog,
                    sources.vulnerabilities());
        } catch (Exception e) {
            return UpgradeLibraries.skipped(UpgradeLibraries.describe(e, report.from() + " and " + report.to()));
        }
    }

    /**
     * The known vulnerabilities before and after the upgrade, of Camel and of the third-party libraries that its
     * components bring, also in the releases on the way.
     *
     * @param  result  the report of the upgrade
     * @param  ids     only these vulnerabilities, or empty for all
     * @param  sources where the libraries and the known vulnerabilities come from
     * @return         the vulnerabilities; only those of Camel when the libraries cannot be compared
     */
    public UpgradeCves cves(Result result, Collection<String> ids, Sources sources) {
        UpgradeReport report = result.report();
        return UpgradeCves.of(report.from(), report.to(), result.data().releases(), ids, report.artifacts(),
                result.data().advisories(), libraries, otherBoms(),
                new RuntimeLibraries(runtime(), report.from(), dependencies, managedBy, sources), catalog,
                sources.vulnerabilities());
    }

    /** The BOMs and the parents of the project that are not of its runtime. */
    private Set<String> otherBoms() {
        return managedBy.keySet().stream().filter(b -> !RuntimeLibraries.isOfRuntime(b))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** Whether the catalog of the Camel CLI has the changes of the version: its own one, and the releases before. */
    private boolean isKnown(String to) {
        return cliVersion != null && to.equals(cliVersion.replace("-SNAPSHOT", ""))
                || data.releases().stream().anyMatch(r -> to.equals(r.getVersion()));
    }

    /** The libraries of camel.jbang.dependencies in application.properties, which have their version. */
    private Set<String> declaredLibraries() {
        Set<String> answer = new HashSet<>();
        String value = properties != null ? properties.getProperty(CamelJBangConstants.DEPENDENCIES) : null;
        if (value != null) {
            for (String dependency : value.split(",")) {
                String[] parts = dependency.trim().replaceFirst("^mvn:", "").split(":");
                if (parts.length >= 3) {
                    answer.add(parts[0] + ":" + parts[1]);
                }
            }
        }
        return answer;
    }

    /** The Spring Boot version or the Quarkus platform of application.properties. */
    private Map<String, String> declaredRuntime() {
        Map<String, String> answer = new HashMap<>();
        if (properties != null) {
            String springBoot = properties.getProperty(CamelJBangConstants.SPRING_BOOT_VERSION);
            if (springBoot != null) {
                answer.put("org.springframework.boot:spring-boot-dependencies", springBoot.trim());
            }
            String quarkus = properties.getProperty(CamelJBangConstants.QUARKUS_VERSION);
            if (quarkus != null) {
                answer.put(properties.getProperty(CamelJBangConstants.QUARKUS_GROUP_ID, QuarkusPlatform.DEFAULT_GROUP_ID)
                           + ":quarkus-camel-bom",
                        quarkus.trim());
            }
        }
        return answer;
    }

    private InUse fromProperties() {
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
