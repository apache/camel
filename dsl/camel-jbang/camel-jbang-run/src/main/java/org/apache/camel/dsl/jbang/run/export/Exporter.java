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
package org.apache.camel.dsl.jbang.run.export;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import freemarker.template.TemplateNotFoundException;
import org.apache.camel.dsl.jbang.run.catalog.KameletCatalogHelper;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.GenAiDependencyHelper;
import org.apache.camel.dsl.jbang.run.common.PluginExporter;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.RuntimeUtil;
import org.apache.camel.dsl.jbang.run.common.SourceScheme;
import org.apache.camel.dsl.jbang.run.common.TemplateHelper;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.tooling.maven.MavenArtifact;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.maven.MavenResolutionException;
import org.apache.camel.util.CamelCaseOrderedProperties;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;

import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.*;

/**
 * Exports Camel files to a Maven project of a runtime. The exporter holds a copy of the {@link ExportRequest}, and uses
 * the {@link ExportContext} of its caller.
 */
abstract class Exporter {

    static final String CLUSTER_PREFIX = "camel.cluster.";

    /**
     * The settings whose files are copied into the exported project. {@code LOCAL_KAMELET_DIR} is not one of them: its
     * directories are where the {@code kamelet} entries are searched, in order, so the project holds only the Kamelets
     * that the routes use, each from the first directory that has it (CAMEL-28290). The same directories also start
     * {@code camel.component.kamelet.location}, which is written to the settings when a Kamelet file is given to run,
     * and they are skipped there too.
     */
    protected static final String[] SETTINGS_PROP_SOURCE_KEYS = new String[] {
            "camel.main.routesIncludePattern",
            "camel.component.properties.location",
            "camel.component.kamelet.location",
            CLASSPATH_FILES,
            GROOVY_FILES,
            SCRIPT_FILES,
            TLS_FILES,
            JKUBE_FILES,
            "kamelet"
    };

    private static final Pattern PACKAGE_PATTERN = Pattern.compile(
            "^\\s*package\\s+([a-zA-Z][.\\w]*)\\s*;.*$", Pattern.MULTILINE);

    private static final Set<String> EXCLUDED_GROUP_IDS = Set.of("org.fusesource.jansi", "org.apache.logging.log4j");

    private Printer quietPrinter;
    // the dependencies of the export (--dep) before the silent run adds its own, or null when there is no silent run
    private List<String> askedDependencies;
    private Set<PluginExporter> pluginExporters;
    // Map to store deferred symbolic links: target path in the build dir → original source path
    private Map<Path, Path> deferredSymlinks = new HashMap<>();
    // the files of the project that the export writes itself, which are never replaced by symbolic links
    private final Set<Path> generatedFiles = new HashSet<>();
    // an application.properties given as a source file, which is not the profile: the export writes the
    // application.properties of the project from it, as from the profile
    private Path sourceApplicationProperties;
    // the resources of the project that keep their folder, as the exported files refer to them by their path
    protected final Set<String> folderResources = new LinkedHashSet<>();
    // the packages of the exported Java sources that are not in the package of the project, which it must scan too
    protected final Set<String> otherPackages = new TreeSet<>();

    protected final ExportRequest request;
    protected final ExportContext exportContext;
    // where a dev run loads the routes of the files copied to camel/ from (see addRouteLocations)
    private final Set<String> routeLocations = new LinkedHashSet<>();

    protected Exporter(ExportRequest request, ExportContext context) {
        this.request = new ExportRequest(request);
        this.exportContext = context;
    }

    /**
     * Whether the project can be exported to the export directory: the current directory (or one that contains it),
     * whose files are kept, a directory that is empty or does not exist, or one that an earlier export created (it has
     * the {@link ExportHelper#EXPORT_MARKER} file), which the export replaces so no stale files of it are left. The
     * files of any other directory are not deleted without --clean-dir (CAMEL-26912).
     */
    protected boolean canExportTo() {
        if (request.cleanExportDir || ExportHelper.isCurrentDirOrParent(request.exportDir)) {
            return true;
        }
        Path dir = Path.of(request.exportDir);
        if (Files.exists(dir.resolve(ExportHelper.EXPORT_MARKER)) || !ExportHelper.hasVisibleFiles(dir)) {
            return true;
        }
        printer().printErr("Cannot export to " + dir.toAbsolutePath().normalize()
                           + " because it has files that camel export did not create: use --clean-dir to delete them,"
                           + " or export to another directory");
        return false;
    }

    /**
     * Cleans the export directory before the project is copied to it: with --clean-dir, when the user confirms it, or a
     * directory that is not the current directory (see {@link #canExportTo()}).
     *
     * @return 0, or 1 when the user does not confirm --clean-dir
     */
    protected int cleanExportDir() {
        if (request.cleanExportDir) {
            String absPath = Path.of(request.exportDir).toAbsolutePath().toString();
            if (!request.yes && !exportContext.confirm("Are you sure you want to delete " + absPath + "?")) {
                return 1;
            }
            ExportHelper.cleanExportDir(request.exportDir);
        } else if (!ExportHelper.isCurrentDirOrParent(request.exportDir)) {
            // no stale data of an earlier export
            ExportHelper.cleanExportDir(request.exportDir);
        }
        return 0;
    }

    /**
     * Marks the export directory as created by camel export, so the next export to it may replace it. The current
     * directory is not marked: an export from another directory must not delete the files of this one.
     */
    protected void markExportDir() throws IOException {
        if (!ExportHelper.isCurrentDirOrParent(request.exportDir)) {
            Files.writeString(Path.of(request.exportDir).resolve(ExportHelper.EXPORT_MARKER), """
                    # Created by camel export, which replaces the files of this directory when it exports to it again.
                    # Delete this file to keep them: camel export then needs --clean-dir to export here.
                    """);
        }
    }

    /**
     * The directory in the work directory where the project is built, before it is copied to the export directory.
     */
    protected Path buildDir() {
        return request.workDir.resolve("work");
    }

    /**
     * The run settings in the work directory, which the dependency resolver writes.
     */
    protected Path runSettingsFile() {
        return request.workDir.resolve(ExportHelper.RUN_SETTINGS_FILE);
    }

    /**
     * Whether the project is exported with the data that camel run left in the work directory: an export without files
     * exports what was last run.
     */
    protected boolean isRunDataReused() throws IOException {
        return LastRun.isReused(request);
    }

    /**
     * The settings of the last run, which the project is exported with.
     */
    protected Path reuseRunData() throws IOException {
        printer().println("Reusing existing run data: exporting what was last run"
                          + " (to export the files of this directory use: camel export .)");
        return LastRun.settings(request);
    }

    /**
     * Builds a list of repository data maps from a comma-separated repos string, for use with FreeMarker templates.
     */
    protected static List<Map<String, Object>> buildRepositoryList(String repos) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (repos != null && !repos.isEmpty()) {
            int i = 1;
            for (String repo : repos.split(",")) {
                Map<String, Object> r = new HashMap<>();
                // support id=url format (used by camel.extra.repos)
                int eq = repo.indexOf('=');
                if (eq > 0 && eq < repo.length() - 1 && !repo.startsWith("http")) {
                    r.put("id", repo.substring(0, eq));
                    r.put("url", repo.substring(eq + 1));
                } else {
                    r.put("id", "custom" + i++);
                    r.put("url", repo);
                }
                String url = (String) r.get("url");
                r.put("isSnapshot", url.contains("snapshots"));
                result.add(r);
            }
        }
        return result;
    }

    /**
     * Builds a list of dependency data maps from the deps set, for use with FreeMarker templates.
     */
    protected List<Map<String, Object>> buildDependencyList(Set<String> deps) {
        List<MavenGav> gavs = new ArrayList<>();
        for (String dep : deps) {
            MavenGav gav = parseMavenGav(dep);
            String gid = gav.getGroupId();
            if ("org.apache.camel".equals(gid)) {
                if (gav.getArtifactId() != null && gav.getArtifactId().startsWith("camel-test-infra-")) {
                    // camel-test-infra-* is not managed by the BOM, use Camel version
                    gav.setVersion(request.camelVersion);
                } else {
                    // uses BOM so version should not be included
                    gav.setVersion(null);
                }
            }
            gavs.add(gav);
        }

        ExportHelper.removeDuplicateArtifacts(gavs);

        // sort artifacts
        gavs.sort(ExportHelper.mavenGavComparator());

        List<Map<String, Object>> result = new ArrayList<>();
        for (MavenGav gav : gavs) {
            Map<String, Object> dep = new HashMap<>();
            dep.put("groupId", gav.getGroupId());
            dep.put("artifactId", gav.getArtifactId());
            dep.put("version", gav.getVersion());
            dep.put("scope", gav.getScope());
            dep.put("isLib", "lib".equals(gav.getPackaging()));
            dep.put("isKameletsUtils", "camel-kamelets-utils".equals(gav.getArtifactId()));
            result.add(dep);
        }
        return result;
    }

    /**
     * Formats build properties as XML property lines for inclusion in POM templates.
     */
    protected void enrichParentPom(Map<String, Object> model) {
        if (request.parentPom != null) {
            MavenGav gav = MavenGav.parseStrictGav(request.parentPom);
            model.put("ParentGroupId", gav.getGroupId());
            model.put("ParentArtifactId", gav.getArtifactId());
            model.put("ParentVersion", gav.getVersion());
        }
    }

    protected String formatBuildProperties() {
        Properties properties = mapBuildProperties();

        if (!request.skipPlugins) {
            Set<PluginExporter> exporters = pluginExporters();

            for (PluginExporter exporter : exporters) {
                exporter.getBuildProperties().forEach(properties::putIfAbsent);
            }
        }

        return properties.entrySet().stream()
                .map(item -> String.format("        <%s>%s</%s>", item.getKey(), item.getValue(), item.getKey()))
                .collect(Collectors.joining(System.lineSeparator()));
    }

    /**
     * Exports the project.
     *
     * @return 0 when the project was exported, or the exit code of the failure
     */
    public abstract Integer export() throws Exception;

    protected Integer runSilently(boolean ignoreLoadingError, boolean lazyBean, boolean verbose) throws Exception {
        if (request.kameletsVersion == null) {
            request.kameletsVersion = VersionHelper.extractKameletsVersion();
        }
        ExportRequest silent = new ExportRequest(request);
        silent.ignoreLoadingError = ignoreLoadingError;
        silent.lazyBean = lazyBean;
        silent.verbose = verbose;
        // the silent run adds the dependencies it needs itself to the same list
        askedDependencies = List.copyOf(request.dependencies);
        return exportContext.getDependencyResolver().resolve(silent, exportContext);
    }

    protected void addDependencies(String... deps) {
        var depsArray = Optional.ofNullable(deps).orElse(new String[0]);
        request.dependencies.addAll(Arrays.asList(depsArray));
    }

    /**
     * @deprecated Use {@link #formatBuildProperties()} instead for FreeMarker templates.
     */
    @Deprecated
    protected String replaceBuildProperties(String context) {
        String mavenProperties = formatBuildProperties();
        if (!mavenProperties.isEmpty()) {
            context = context.replaceFirst(Pattern.quote("{{ .BuildProperties }}"),
                    Matcher.quoteReplacement(mavenProperties));
        } else {
            context = context.replaceFirst(Pattern.quote("{{ .BuildProperties }}"), "");
        }
        return context;
    }

    /**
     * The dependencies of the exported project, with a single one per groupId:artifactId, whatever notation each of
     * them uses, as a pom.xml may name an artifact only once (Maven 3.10 onwards fails the build when it does).
     */
    protected final Set<String> resolveDependencies(Path settings, Path profile) throws Exception {
        Set<String> answer = doResolveDependencies(settings, profile);
        removePluginDependencies(answer);
        removeDuplicateDependencies(answer);
        return answer;
    }

    /**
     * Removes the dependencies the plugins ask to remove, after all dependencies are collected (routes, --dep, plugins
     * and the runtime exporter). Matched by groupId:artifactId on the coordinates as collected, in any notation, see
     * {@link PluginExporter#getDependenciesToRemove(RuntimeType)}. The camel-main runtime can still add camel:health
     * afterwards.
     */
    private void removePluginDependencies(Set<String> answer) {
        if (request.skipPlugins) {
            return;
        }
        Set<String> toBeRemoved = new HashSet<>();
        for (PluginExporter exporter : pluginExporters()) {
            for (String d : exporter.getDependenciesToRemove(request.runtime)) {
                MavenGav gav = MavenGav.parseGav(d);
                toBeRemoved.add(gav.getGroupId() + ":" + gav.getArtifactId());
            }
        }
        if (!toBeRemoved.isEmpty()) {
            answer.removeIf(d -> {
                MavenGav gav = MavenGav.parseGav(d);
                boolean remove = toBeRemoved.contains(gav.getGroupId() + ":" + gav.getArtifactId());
                if (remove) {
                    printer().printf("Removing dependency %s (asked by an export plugin)%n", d);
                }
                return remove;
            });
        }
    }

    /**
     * Collects the dependencies of the exported project. A runtime exporter adds its own dependencies by overriding
     * this method and calling super first. The duplicates are removed afterwards by
     * {@link #resolveDependencies(Path, Path)}, as the same artifact can be named in another notation
     * ({@code camel:micrometer-prometheus} and {@code mvn:org.apache.camel:camel-micrometer-prometheus:4.23.0} are the
     * same artifact).
     */
    protected Set<String> doResolveDependencies(Path settings, Path profile) throws Exception {
        Set<String> answer = new TreeSet<>((o1, o2) -> {
            // favour org.apache.camel first
            boolean c1 = o1.contains("org.apache.camel:");
            boolean c2 = o2.contains("org.apache.camel:");
            if (c1 && !c2) {
                return -1;
            } else if (!c1 && c2) {
                return 1;
            }
            return o1.compareTo(o2);
        });

        if (request.kameletsVersion == null) {
            request.kameletsVersion = VersionHelper.extractKameletsVersion();
        }

        // custom dependencies
        for (String d : request.dependencies) {
            answer.add(normalizeDependency(d));
        }

        List<String> lines = RuntimeUtil.loadPropertiesLines(settings);

        // check if we use custom and/or official ASF kamelets
        List<String> officialKamelets = null;
        boolean kamelets = false;
        boolean asfKamelets = false;
        for (String line : lines) {
            if (line.startsWith("kamelet=")) {
                kamelets = true;
                if (officialKamelets == null) {
                    // the Kamelet catalog is downloaded only for an integration that uses Kamelets: it is about 38 MB
                    // with its dependencies on a first export (CAMEL-26912)
                    officialKamelets = KameletCatalogHelper.findKameletNames(request.kameletsVersion,
                            request.mavenResolver.repos());
                }
                String name = StringHelper.after(line, "kamelet=");
                if (officialKamelets.contains(name)) {
                    asfKamelets = true;
                    break;
                }
            }
        }
        // any other custom kamelets that are loaded via routes
        kamelets |= lines.stream()
                .anyMatch(l -> (l.startsWith("camel.main.routesIncludePattern=") && l.contains(".kamelet.yaml"))
                        || l.startsWith("camel.component.kamelet.location=") && l.contains(".kamelet.yaml"));
        for (String line : lines) {
            if (line.startsWith("dependency=")) {
                String v = StringHelper.after(line, "dependency=");
                // skip endpointdsl as its already included, and core-languages and java-joor as
                // we let quarkus compile
                boolean skip = v == null || v.contains("org.apache.camel:camel-core-languages")
                        || v.contains("org.apache.camel:camel-java-joor-dsl")
                        || v.contains("camel-endpointdsl")
                        || (v.contains("org.apache.camel.kamelets:camel-kamelets"))
                        || !(kamelets) && v.contains("org.apache.camel:camel-kamelet");
                if (!skip) {
                    answer.add(v);
                }
                if (kamelets && v != null && v.contains("org.apache.camel:camel-kamelet")) {
                    // kamelets also need yaml-dsl
                    answer.add("camel:kamelet");
                    answer.add("camel:yaml-dsl");
                    if (asfKamelets) {
                        // include JARs for official ASF kamelets
                        answer.add("org.apache.camel.kamelets:camel-kamelets:" + request.kameletsVersion);
                        if (VersionHelper.compare(request.camelVersion, "4.10.0") < 0) {
                            answer.add("org.apache.camel.kamelets:camel-kamelets-utils:" + request.kameletsVersion);
                        }
                    }
                }
            } else if (line.startsWith(DEPENDENCIES + "=")) {
                String deps = StringHelper.after(line, DEPENDENCIES + "=");
                if (!deps.isEmpty()) {
                    for (String d : deps.split(",")) {
                        answer.add(d.trim());
                        if (kamelets && d.contains("org.apache.camel:camel-kamelet")) {
                            // kamelets also need yaml-dsl
                            answer.add("camel:kamelet");
                            answer.add("camel:yaml-dsl");
                            if (asfKamelets) {
                                // include JARs for official ASF kamelets
                                answer.add("org.apache.camel.kamelets:camel-kamelets:" + request.kameletsVersion);
                                if (VersionHelper.compare(request.camelVersion, "4.10.0") < 0) {
                                    answer.add("org.apache.camel.kamelets:camel-kamelets-utils:" + request.kameletsVersion);
                                }
                            }
                        }
                    }
                }
            } else if (line.startsWith(DEPENDENCIES_MAIN + "=") && request.runtime == RuntimeType.main) {
                addRuntimeSpecificDependencies(StringHelper.after(line, DEPENDENCIES_MAIN + "="), answer);
            } else if (line.startsWith(DEPENDENCIES_SPRING_BOOT + "=")
                    && (request.runtime == RuntimeType.springBoot)) {
                addRuntimeSpecificDependencies(StringHelper.after(line, DEPENDENCIES_SPRING_BOOT + "="), answer);
            } else if (line.startsWith(DEPENDENCIES_QUARKUS + "=") && request.runtime == RuntimeType.quarkus) {
                addRuntimeSpecificDependencies(StringHelper.after(line, DEPENDENCIES_QUARKUS + "="), answer);
            } else if (line.startsWith(CLASSPATH_FILES + "=")) {
                String deps = StringHelper.after(line, CLASSPATH_FILES + "=");
                if (!deps.isEmpty()) {
                    for (String d : deps.split(",")) {
                        // special to include local JARs in export lib folder
                        if (d.endsWith(".jar")) {
                            answer.add("lib:" + d.trim());
                        }
                    }
                }
            } else if (line.startsWith("camel.main.routesIncludePattern=")) {
                String routes = StringHelper.after(line, "camel.main.routesIncludePattern=");
                if (!routes.isEmpty()) {
                    for (String r : routes.split(",")) {
                        String ext = FileUtil.onlyExt(r, true);
                        if (ext != null) {
                            // java is moved into src/main/java and compiled during build
                            // for the other DSLs we need to add dependencies
                            if ("xml".equals(ext)) {
                                answer.add("mvn:org.apache.camel:camel-xml-io-dsl");
                            } else if ("yaml".equals(ext)) {
                                answer.add("mvn:org.apache.camel:camel-yaml-dsl");
                                // is it a kamelet?
                                ext = FileUtil.onlyExt(r, false);
                                if ("kamelet.yaml".equals(ext)) {
                                    answer.add("camel:kamelet");
                                    if (asfKamelets) {
                                        // include JARs for official ASF kamelets
                                        answer.add("mvn:org.apache.camel.kamelets:camel-kamelets:" + request.kameletsVersion);
                                        if (VersionHelper.compare(request.camelVersion, "4.10.0") < 0) {
                                            answer.add("mvn:org.apache.camel.kamelets:camel-kamelets-utils:"
                                                       + request.kameletsVersion);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (kamelets && line.startsWith("camel.component.kamelet.location=")) {
                // kamelets need yaml-dsl
                answer.add("camel:kamelet");
                answer.add("camel:yaml-dsl");
                if (asfKamelets) {
                    // include JARs for official ASF kamelets
                    answer.add("mvn:org.apache.camel.kamelets:camel-kamelets:" + request.kameletsVersion);
                    if (VersionHelper.compare(request.camelVersion, "4.10.0") < 0) {
                        answer.add("mvn:org.apache.camel.kamelets:camel-kamelets-utils:" + request.kameletsVersion);
                    }
                }
            } else if (line.startsWith("modeline=")) {
                answer.add("camel:dsl-modeline");
            }
        }

        // include custom dependencies defined in the application and active profile
        if (profile != null) {
            Properties prop = new CamelCaseOrderedProperties();
            if (Files.exists(profile)) {
                RuntimeUtil.loadProperties(prop, profile);
            }
            if (request.profile != null) {
                Path activeProfile = profile.resolveSibling(
                        "application-" + request.profile + ".properties");
                if (Files.exists(activeProfile)) {
                    RuntimeUtil.loadProperties(prop, activeProfile);
                }
            }
            for (String d : RuntimeUtil.getDependenciesAsArray(prop)) {
                answer.add(d.trim());
            }
            // automatic add needed dependencies when dev-console is enabled
            if ("true".equalsIgnoreCase(prop.getProperty("camel.main.devConsoleEnabled"))
                    || "true".equalsIgnoreCase(prop.getProperty("camel.management.devConsoleEnabled"))
                    || "true".equalsIgnoreCase(prop.getProperty("camel.server.devConsoleEnabled"))) {
                answer.add("camel:console");
                answer.add("camel:management");
            }
            // automatic add needed dependencies when main server enabled plugins
            if ("true".equalsIgnoreCase(prop.getProperty("camel.management.jolokiaEnabled"))
                    || "true".equalsIgnoreCase(prop.getProperty("camel.server.jolokiaEnabled"))) {
                answer.add("camel:platform-http-jolokia");
            }
            if ("true".equalsIgnoreCase(prop.getProperty("camel.management.metricsEnabled"))
                    || "true".equalsIgnoreCase(prop.getProperty("camel.server.metricsEnabled"))) {
                answer.add("camel:micrometer-prometheus");
            }
            // automatic add needed dependencies when opentelemetry is enabled
            if (prop.stringPropertyNames().stream().anyMatch(k -> k.startsWith("camel.opentelemetry2."))) {
                answer.add("camel:opentelemetry2");
            } else if (prop.stringPropertyNames().stream().anyMatch(k -> k.startsWith("camel.opentelemetry."))) {
                answer.add("camel:opentelemetry");
            }
            // automatic add needed dependencies when LRA saga is enabled
            if (prop.stringPropertyNames().stream().anyMatch(k -> k.startsWith("camel.lra."))) {
                answer.add("camel:lra");
            }
            // automatic add needed dependencies when jasypt is configured
            if (prop.stringPropertyNames().stream().anyMatch(k -> k.startsWith("camel.security.jasypt."))) {
                answer.add("camel:jasypt");
            }
        }

        if (!request.skipPlugins) {
            Set<PluginExporter> exporters = pluginExporters();

            for (PluginExporter exporter : exporters) {
                answer.addAll(exporter.getDependencies(request.runtime));
            }
        }

        // automatic add hibernate as JPA provider when using camel-jpa
        if (answer.stream().anyMatch(s -> s.contains("camel-jpa") || s.equals("camel:jpa"))) {
            answer.add("mvn:org.hibernate.orm:hibernate-core");
        }

        // add GenAI observability when silent-run / profile deps already include GenAI artifacts
        Properties exportProperties = new CamelCaseOrderedProperties();
        if (profile != null && Files.exists(profile)) {
            RuntimeUtil.loadProperties(exportProperties, profile);
        }
        if (profile != null && request.profile != null) {
            Path activeProfile = profile.resolveSibling(
                    "application-" + request.profile + ".properties");
            if (Files.exists(activeProfile)) {
                RuntimeUtil.loadProperties(exportProperties, activeProfile);
            }
        }
        GenAiDependencyHelper.addAiObservabilityIfNeeded(answer, exportProperties, request.observe);

        return answer;
    }

    /**
     * Keeps a single dependency per groupId:artifactId (the first), whatever notation each of them uses, but an
     * explicit --dep version always wins over an auto-detected dependency for the same groupId:artifactId (e.g. a JDBC
     * driver whose version is inferred from the camel-dependencies BOM).
     */
    private void removeDuplicateDependencies(Set<String> answer) {
        Set<String> preferred = new HashSet<>();
        for (String d : request.dependencies) {
            String line = normalizeDependency(d);
            MavenGav gav = MavenGav.parseGav(line);
            if (gav.getVersion() != null && !gav.getVersion().isBlank()) {
                preferred.add(line);
            }
        }
        Map<String, String> kept = new HashMap<>();
        Set<String> toBeRemoved = new HashSet<>();
        for (String line : answer) {
            MavenGav gav = MavenGav.parseGav(line);
            // a local JAR is its path: lib:C:/libs/a.jar is not the artifact lib:C
            String ga = line.startsWith("lib:") ? line : gav.getGroupId() + ":" + gav.getArtifactId();
            String existing = kept.get(ga);
            if (existing == null) {
                kept.put(ga, line);
            } else if (preferred.contains(line) && !preferred.contains(existing)) {
                // the user-supplied --dep version takes precedence over the auto-detected one
                toBeRemoved.add(existing);
                kept.put(ga, line);
            } else {
                toBeRemoved.add(line);
            }
        }
        answer.removeAll(toBeRemoved);
    }

    /**
     * Whether the dependencies name the given {@code org.apache.camel} artifact, in any of the notations they use
     * ({@code camel:platform-http} and {@code mvn:org.apache.camel:camel-platform-http:4.23.0} are the same artifact).
     */
    protected static boolean hasCamelArtifact(Set<String> deps, String artifactId) {
        return deps.stream().anyMatch(d -> isCamelArtifact(d, artifactId));
    }

    /**
     * Removes the given {@code org.apache.camel} artifact from the dependencies, in any of the notations they use.
     */
    protected static void removeCamelArtifact(Set<String> deps, String artifactId) {
        deps.removeIf(d -> isCamelArtifact(d, artifactId));
    }

    /**
     * Removes the modules of the HTTP server of Camel Main, which the silent run (that is Camel Main) has downloaded,
     * for a runtime that has an HTTP server of its own. A module that the user asks for is kept.
     */
    protected void removeCamelMainHttpServer(Set<String> deps, Path profile) throws Exception {
        List<String> asked = new ArrayList<>(askedDependencies != null ? askedDependencies : request.dependencies);
        if (profile != null && Files.exists(profile)) {
            Properties prop = new CamelCaseOrderedProperties();
            RuntimeUtil.loadProperties(prop, profile);
            for (String key : List.of(DEPENDENCIES,
                    request.runtime == RuntimeType.quarkus ? DEPENDENCIES_QUARKUS : DEPENDENCIES_SPRING_BOOT)) {
                asked.addAll(Arrays.asList(prop.getProperty(key, "").split(",")));
            }
        }
        Set<String> keep = new HashSet<>();
        for (String dep : asked) {
            if (!dep.isBlank()) {
                MavenGav gav = MavenGav.parseGav(normalizeDependency(dep.trim()));
                keep.add(gav.getGroupId() + ":" + gav.getArtifactId());
            }
        }

        List<String> remove = new ArrayList<>(
                List.of("org.apache.camel:camel-platform-http-main", "org.apache.camel:camel-platform-http-vertx",
                        "org.apache.camel:camel-platform-http-jolokia"));
        if (hasCamelArtifact(deps, "camel-observability-services")) {
            // the starter and the extension have the metrics of the runtime
            remove.add("org.apache.camel:camel-micrometer-prometheus");
            remove.add("io.micrometer:micrometer-core");
        }
        remove.removeAll(keep);

        boolean http = hasCamelArtifact(deps, "camel-platform-http-main")
                || hasCamelArtifact(deps, "camel-platform-http-vertx");
        deps.removeIf(d -> {
            MavenGav gav = MavenGav.parseGav(d);
            return remove.contains(gav.getGroupId() + ":" + gav.getArtifactId());
        });
        if (http && !hasCamelArtifact(deps, "camel-platform-http")) {
            deps.add("mvn:org.apache.camel:camel-platform-http");
        }
    }

    private static boolean isCamelArtifact(String dep, String artifactId) {
        MavenGav gav = MavenGav.parseGav(dep);
        return "org.apache.camel".equals(gav.getGroupId()) && artifactId.equals(gav.getArtifactId());
    }

    private static void addRuntimeSpecificDependencies(String deps, Set<String> answer) {
        if (!deps.isEmpty()) {
            for (String d : deps.split(",")) {
                answer.add(d.trim());
            }
        }
    }

    /** resource:classpath:x or resource:file:x in a route file: the file x is referenced by its path. */
    private static final Pattern RESOURCE_REF_PATTERN = Pattern.compile("resource:(?:classpath|file):([^\"'\\s?&,]+)");

    /**
     * The paths of the files the route files (camel.main.routesIncludePattern) reference as resource:classpath: or
     * resource:file:, as written in the reference (a relative path, or a bare name), so the export can keep them where
     * the reference resolves. A file: route is read from the file system, a classpath: route from the classpath.
     */
    private static Set<String> resourceReferencedFiles(String routeFiles) {
        Set<String> paths = new HashSet<>();
        if (routeFiles == null || routeFiles.isBlank()) {
            return paths;
        }
        for (String f : routeFiles.split(",")) {
            f = f.trim();
            String scheme = getScheme(f);
            if (scheme != null) {
                f = f.substring(scheme.length() + 1);
            }
            String content = null;
            try {
                if ("classpath".equals(scheme)) {
                    try (InputStream is = Exporter.class.getClassLoader().getResourceAsStream(f)) {
                        content = is != null ? new String(is.readAllBytes(), StandardCharsets.UTF_8) : null;
                    }
                } else if (scheme == null || "file".equals(scheme)) {
                    Path path = Paths.get(f);
                    content = Files.isRegularFile(path) ? Files.readString(path) : null;
                }
            } catch (IOException e) {
                // ignore: the file is copied as is
            }
            if (content == null) {
                continue;
            }
            Matcher m = RESOURCE_REF_PATTERN.matcher(content);
            while (m.find()) {
                String ref = m.group(1);
                if (ref.startsWith("./")) {
                    ref = ref.substring(2);
                }
                paths.add(ref);
            }
        }
        return paths;
    }

    /** Whether the file is one the routes reference as a resource: by its path, or by its name alone. */
    private static boolean isResourceReferenced(Set<String> referenced, String file) {
        String name = FileUtil.stripPath(file);
        for (String ref : referenced) {
            if (file.equals(ref) || file.endsWith("/" + ref) || name.equals(ref)) {
                return true;
            }
        }
        return false;
    }

    protected void copySourceFiles(
            Path settings, Path profile, Path srcJavaDirRoot, Path srcJavaDir, Path srcResourcesDir, Path srcCamelResourcesDir,
            Path srcKameletsResourcesDir, String packageName)
            throws Exception {

        // read the settings file and find the files to copy
        Properties prop = new CamelCaseOrderedProperties();
        RuntimeUtil.loadProperties(prop, settings);

        // LOCAL_KAMELET_DIR may contain multiple comma-separated directories, each optionally
        // prefixed with "file:".  Strip the scheme from each element individually so that
        // Paths.get() receives a clean file system path.
        List<String> localKameletDirs = new ArrayList<>();
        String localKameletDirRaw = prop.getProperty(LOCAL_KAMELET_DIR);
        if (localKameletDirRaw != null) {
            for (String part : localKameletDirRaw.split(",")) {
                part = part.trim();
                if (part.isEmpty()) {
                    continue;
                }
                String scheme = getScheme(part);
                if (scheme != null) {
                    part = part.substring(scheme.length() + 1);
                }
                localKameletDirs.add(part);
            }
        }
        // the files the routes reference as resource:classpath:x or resource:file:x (a Groovy mapping script used as an
        // expression): they stay at the resources root, where the reference resolves, instead of camel-groovy where
        // they would be compiled as scripts and be out of reach of the reference (CAMEL-24853)
        Set<String> resourceReferenced = resourceReferencedFiles(prop.getProperty("camel.main.routesIncludePattern"));
        // the files in subfolders that the exported files refer to by their path keep their folder (CAMEL-28975)
        SubfolderResources subfolders = SubfolderResources.find(
                request.baseDir != null ? request.baseDir : Path.of("."), exportedFiles(prop, profile));
        folderResources.clear();
        otherPackages.clear();
        // the file of the project that each file of the export is copied to: two files must not end up as one
        Map<Path, Path> copied = new HashMap<>();
        // the application.properties of the project is written from the profile (see copySettingsAndProfile), so
        // another application.properties given as a source file cannot be exported beside it
        Path generatedApplicationProperties = srcResourcesDir.resolve("application.properties");
        sourceApplicationProperties = null;
        if (profile != null && Files.isRegularFile(profile)) {
            claim(copied, Map.of(generatedApplicationProperties, profile));
        }

        for (String k : SETTINGS_PROP_SOURCE_KEYS) {
            String files;
            if ("kamelet".equals(k)) {
                // special for kamelet as there can be multiple entries
                files = RuntimeUtil.loadPropertiesLines(settings).stream()
                        .filter(l -> l.startsWith("kamelet="))
                        .map(l -> StringHelper.after(l, "="))
                        .collect(Collectors.joining(","));
            } else {
                files = prop.getProperty(k);
            }
            if (files != null && !files.isEmpty()) {
                for (String f : files.split(",")) {
                    String scheme = getScheme(f);
                    if (scheme != null) {
                        f = f.substring(scheme.length() + 1);
                    }
                    if ("github".equals(scheme)) {
                        continue;
                    }
                    if ("camel.component.kamelet.location".equals(k) && localKameletDirs.contains(f)) {
                        continue;
                    }
                    if (CLASSPATH_FILES.equals(k) && f.endsWith(".jar")) {
                        // a local JAR is a dependency in the lib directory (see copyLocalLibDependencies)
                        continue;
                    }
                    String ext = FileUtil.onlyExt(f, true);
                    String ext2 = FileUtil.onlyExt(f, false);
                    if (!"kamelet".equals(k) && ext == null) {
                        continue;
                    }
                    if (isProfile(profile, f)) {
                        // skip copying profile
                        continue;
                    }
                    boolean java = "java".equals(ext);
                    boolean kamelet = "kamelet".equals(k) || "camel.component.kamelet.location".equals(k)
                            || "kamelet.yaml".equalsIgnoreCase(ext2);
                    boolean camel = !kamelet && "camel.main.routesIncludePattern".equals(k);
                    boolean jkube = JKUBE_FILES.equals(k);
                    boolean script = SCRIPT_FILES.equals(k);
                    boolean groovy = GROOVY_FILES.equals(k);
                    boolean tls = TLS_FILES.equals(k);
                    boolean web = ext != null && List.of("css", "html", "ico", "jpeg", "jpg", "js", "png").contains(ext);
                    String location = groovy || CLASSPATH_FILES.equals(k)
                            ? subfolders.classpathLocation(Paths.get(f)) : null;
                    Path targetDir;
                    if (java) {
                        targetDir = srcJavaDir;
                    } else if (camel) {
                        targetDir = srcCamelResourcesDir;
                    } else if (kamelet) {
                        targetDir = srcKameletsResourcesDir;
                    } else if (script) {
                        targetDir = srcJavaDirRoot.getParent().resolve("scripts");
                    } else if (location != null && !isUnderResourceDir(f)) {
                        targetDir = srcResourcesDir.resolve(location).getParent();
                        folderResources.add(location);
                    } else if (groovy && isResourceReferenced(resourceReferenced, f)) {
                        targetDir = srcResourcesDir;
                    } else if (groovy) {
                        targetDir = srcResourcesDir.resolve("camel-groovy");
                    } else if (tls) {
                        targetDir = srcJavaDirRoot.getParent().resolve("tls");
                    } else if (web) {
                        targetDir = srcResourcesDir.resolve("META-INF/resources");
                    } else {
                        // skip files that belong to a resource dir (they are copied with structure preserved later)
                        if (isUnderResourceDir(f)) {
                            continue;
                        }
                        targetDir = srcResourcesDir;
                    }
                    Files.createDirectories(targetDir);

                    Path source;
                    if ("kamelet".equals(k) && !localKameletDirs.isEmpty()) {
                        // search each local-kamelet directory in order; when none has the kamelet
                        // the first directory is used (safeCopy skips a source that does not exist)
                        String kameletFileName = f + ".kamelet.yaml";
                        source = localKameletDirs.stream()
                                .map(dir -> Paths.get(dir, kameletFileName))
                                .filter(Files::exists)
                                .findFirst()
                                .orElse(Paths.get(localKameletDirs.get(0), kameletFileName));
                    } else {
                        source = Paths.get(f);
                    }
                    Path out;
                    if (Files.isDirectory(source)) {
                        out = targetDir;
                    } else {
                        out = targetDir.resolve(source.getFileName());
                    }
                    if (!java) {
                        if (kamelet) {
                            Map<Path, Path> copies = copiesOf(out, source);
                            claim(copied, copies);
                            ExportHelper.safeCopy(source, out, true);
                            deferSymlinks(copies);
                        } else if (jkube) {
                            // file should be renamed and moved into src/main/jkube, by its file name, as JKube reads the
                            // fragments in that directory (a subdirectory is an environment of JKube)
                            String name = source.getFileName().toString()
                                    .replace(".jkube.yaml", ".yaml")
                                    .replace(".jkube.yml", ".yml");
                            out = srcCamelResourcesDir.getParent().getParent().resolve("jkube").resolve(name);
                            Map<Path, Path> copies = copiesOf(out, source);
                            claim(copied, copies);
                            Files.createDirectories(out.getParent());
                            ExportHelper.safeCopy(source, out, true);
                            deferSymlinks(copies);
                        } else if ((scheme == null || "file".equals(scheme)) && out.toAbsolutePath().normalize()
                                .equals(generatedApplicationProperties.toAbsolutePath().normalize())
                                && Files.isRegularFile(source)) {
                            // an application.properties from another directory is the profile of the project: it is
                            // not copied (nor linked in dev mode), as the export writes the application.properties of
                            // the project from it (CAMEL-28407)
                            claim(copied, copiesOf(out, source));
                            sourceApplicationProperties = source;
                        } else {
                            Map<Path, Path> copies = copiesOf(out, source);
                            claim(copied, copies);
                            Files.createDirectories(out.getParent());
                            ExportHelper.safeCopy(getClass().getClassLoader(), scheme, source, out, true);
                            deferSymlinks(copies);
                            if (camel) {
                                addRouteLocations(scheme, copies);
                            }
                        }
                    } else {
                        // need to append package name in java source file
                        List<String> lines = Files.readAllLines(source);
                        Optional<String> hasPackage = lines.stream().filter(l -> l.trim().startsWith("package ")).findFirst();
                        OutputStream fos;

                        if (hasPackage.isPresent()) {
                            String pn = determinePackageName(hasPackage.get());
                            if (pn != null) {
                                Path dir = srcJavaDirRoot.resolve(pn.replace('.', '/'));
                                Files.createDirectories(dir);
                                out = dir.resolve(source.getFileName());
                                if (packageName != null && !(pn + ".").startsWith(packageName + ".")) {
                                    otherPackages.add(pn);
                                }
                            } else {
                                throw new IOException("Cannot determine package name from source: " + source);
                            }
                        } else {
                            if (request.javaLiveReload) {
                                out = srcJavaDirRoot.resolve(source.getFileName());
                            } else {
                                if (packageName != null && !"false".equalsIgnoreCase(packageName)) {
                                    lines.add(0, "");
                                    lines.add(0, "package " + packageName + ";");
                                }
                            }
                        }
                        Map<Path, Path> copies = copiesOf(out, source);
                        claim(copied, copies);
                        if (request.javaLiveReload) {
                            ExportHelper.safeCopy(source, out, true);
                            deferSymlinks(copies);
                        } else {
                            fos = Files.newOutputStream(out);
                            for (String line : lines) {
                                adjustJavaSourceFileLine(line, fos);
                                fos.write(line.getBytes(StandardCharsets.UTF_8));
                                fos.write("\n".getBytes(StandardCharsets.UTF_8));
                            }
                            IOHelper.close(fos);
                        }
                    }
                }
            }
        }

        for (Map.Entry<String, Path> entry : subfolders.files().entrySet()) {
            Path source = entry.getValue();
            if (isExported(copied, source)) {
                continue;
            }
            Path out = srcResourcesDir.resolve(entry.getKey());
            Map<Path, Path> copies = copiesOf(out, source);
            claim(copied, copies);
            Files.createDirectories(out.getParent());
            ExportHelper.safeCopy(source, out, true);
            deferSymlinks(copies);
            folderResources.add(entry.getKey());
        }

        copyResourceDirs(srcResourcesDir);

        if (!request.skipPlugins) {
            Set<PluginExporter> exporters = pluginExporters();

            for (PluginExporter exporter : exporters) {
                exporter.addSourceFiles(srcJavaDirRoot.getParent().getParent().getParent(),
                        packageName, outPrinter());
            }
        }
    }

    /**
     * The local files that are exported, which are read for the files that they refer to.
     */
    private static Set<Path> exportedFiles(Properties settings, Path profile) {
        Set<Path> answer = new LinkedHashSet<>();
        if (profile != null) {
            answer.add(profile);
        }
        for (String k : SETTINGS_PROP_SOURCE_KEYS) {
            // the entries of kamelet are names, not files
            String files = "kamelet".equals(k) ? null : settings.getProperty(k);
            if (files == null) {
                continue;
            }
            for (String f : files.split(",")) {
                String scheme = getScheme(f);
                if (scheme != null && !"file".equals(scheme)) {
                    continue;
                }
                try {
                    answer.add(Paths.get(scheme != null ? f.substring(scheme.length() + 1) : f));
                } catch (InvalidPathException e) {
                    // not a file, such as a pattern
                }
            }
        }
        return answer;
    }

    private static boolean isExported(Map<Path, Path> copied, Path source) {
        return copied.containsValue(source.toAbsolutePath().normalize());
    }

    private void copyResourceDirs(Path srcResourcesDir) throws Exception {
        if (request.resourceDirs == null || request.resourceDirs.isEmpty()) {
            return;
        }
        for (String dir : request.resourceDirs) {
            Path dirPath = ExportHelper.validateResourceDir(dir);
            // use the last component as the target directory name
            // so ../shared/schemas -> src/main/resources/schemas/
            Path baseName = dirPath.getFileName();
            for (Path source : ExportHelper.walkResourceDir(dirPath)) {
                Path relativePath = dirPath.relativize(source);
                Path target = srcResourcesDir.resolve(baseName).resolve(relativePath);
                Files.createDirectories(target.getParent());
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private boolean isUnderResourceDir(String file) {
        if (request.resourceDirs == null || request.resourceDirs.isEmpty()) {
            return false;
        }
        Path filePath = Paths.get(file).normalize();
        for (String dir : request.resourceDirs) {
            Path dirPath = Paths.get(dir).normalize();
            if (filePath.startsWith(dirPath)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Claims the file of the project that a file of the export is copied to: two files with the same name in different
     * directories (x/route.camel.yaml and y/route.camel.yaml) would be the same file of the project, and one of them
     * would be lost (CAMEL-26912). The same file given twice is copied once. The copies are those of
     * {@link #copiesOf(Path, Path)}, so a directory claims each of its files, not the directory of the project they are
     * copied into.
     */
    private void claim(Map<Path, Path> copied, Map<Path, Path> copies) {
        for (Map.Entry<Path, Path> file : copies.entrySet()) {
            Path from = file.getValue().toAbsolutePath().normalize();
            Path target = file.getKey().toAbsolutePath().normalize();
            Path previous = copied.putIfAbsent(target, from);
            if (previous != null && !previous.equals(from)) {
                Path build = buildDir().toAbsolutePath().normalize();
                Path name = target.startsWith(build) ? build.relativize(target) : target;
                throw new ExportException(
                        "Cannot export " + previous + " and " + from + " as both would be "
                                          + name.toString().replace('\\', '/')
                                          + " in the exported project: rename one of them");
            }
        }
    }

    /**
     * Whether the file given in the settings is the profile, which is not copied as a source file, as the export writes
     * the application.properties of the project from it. The file is given as a path, such as
     * {@code ./application.properties} or {@code demo/application.properties} for camel run, or as a bare name.
     */
    private static boolean isProfile(Path profile, String file) {
        if (profile == null || profile.getFileName() == null) {
            return false;
        }
        if (profile.getFileName().toString().equals(file)) {
            return true;
        }
        try {
            Path path = Paths.get(file);
            return path.getParent() != null
                    && path.toAbsolutePath().normalize().equals(profile.toAbsolutePath().normalize());
        } catch (InvalidPathException e) {
            // not a path of a file, such as a pattern with a wildcard on Windows
            return false;
        }
    }

    /**
     * Registers the files of the project that a source is copied to, to be replaced by symbolic links to the source in
     * dev mode (see {@link #createDeferredSymlinks(Path, Path)}). A directory registers each of its files: the
     * directory of the project they are copied into also holds other files, and cannot be a link to the source.
     */
    private void deferSymlinks(Map<Path, Path> copies) {
        if (request.symbolicLink) {
            deferredSymlinks.putAll(copies);
        }
    }

    /**
     * Whether an entry of camel.main.routesIncludePattern is a local route that the export copies to camel/: a file: or
     * classpath: route, but not a Java route (compiled in src/main/java) nor a Kamelet (copied to kamelets/).
     */
    static boolean copiesRoutesToCamelDir(String... entries) {
        return Arrays.stream(entries)
                .map(String::trim)
                .anyMatch(n -> (n.startsWith("file:") || n.startsWith("classpath:"))
                        && !n.endsWith(".java") && !n.endsWith(".kamelet.yaml"));
    }

    /**
     * Records where a dev run loads the routes of the files copied to camel/ from (see
     * {@link ExportRequest#routesFromSourceFiles}): these are the routes that Camel Main loads from camel/ by default
     * (classpath:camel/*), which an explicit camel.main.routesIncludePattern replaces. A local file is loaded from
     * where it is, which the route reload watches, and a file copied from the classpath from its copy in camel/. A file
     * that was not copied (its source does not exist) is left out, as before.
     * <p>
     * A local file whose path Camel would read differently (such as a folder named c++) is also loaded from its copy:
     * see {@link #readAsWritten(String)}.
     */
    private void addRouteLocations(String scheme, Map<Path, Path> copies) {
        for (Map.Entry<Path, Path> copy : copies.entrySet()) {
            Path target = copy.getKey();
            Path from = copy.getValue();
            if (!Files.isRegularFile(target)) {
                continue;
            }
            String file = from.toAbsolutePath().normalize().toString();
            if ((scheme == null || "file".equals(scheme)) && Files.isRegularFile(from) && readAsWritten(file)) {
                routeLocations.add("file:" + file);
            } else {
                // the classpath resolver URL-decodes the name too (a+b.camel.yaml)
                String name = target.getFileName().toString();
                routeLocations.add("classpath:camel/" + name.replace("%", "%25").replace("+", "%2B"));
            }
        }
    }

    /**
     * Whether Camel Main reads a file: location of this path, in camel.main.routesIncludePattern, as written: the
     * pattern is a list split on commas, with ant wildcards (* and ?) and property placeholders ({{ }}), and outside
     * Windows a backslash is taken as a separator. Its resource loader also URL-decodes the location, and keeps it as
     * it is when it cannot be decoded (a % that is not an escape, as in 100%), while the route reload reads it as it
     * is: a path that decodes to another one (a + or an escape such as %41) cannot be written so that both find the
     * file.
     */
    static boolean readAsWritten(String path) {
        if (path.contains(",") || path.contains("*") || path.contains("?") || path.contains("{{") || path.contains("}}")
                || File.separatorChar != '\\' && path.indexOf('\\') >= 0) {
            return false;
        }
        try {
            return URLDecoder.decode(path, StandardCharsets.UTF_8).equals(path);
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    /**
     * The files that a source is copied to, each with the file it is copied from. A directory gives its regular files,
     * not those of its subdirectories, as {@link ExportHelper#safeCopy(Path, Path, boolean)} copies only those.
     */
    private static Map<Path, Path> copiesOf(Path out, Path source) throws IOException {
        if (!Files.isDirectory(source)) {
            return Map.of(out, source);
        }
        Map<Path, Path> files = new LinkedHashMap<>();
        try (Stream<Path> children = Files.list(source)) {
            for (Path child : children.filter(Files::isRegularFile).sorted().toList()) {
                files.put(out.resolve(child.getFileName()), child);
            }
        }
        return files;
    }

    protected void adjustJavaSourceFileLine(String line, OutputStream fos) throws Exception {
        // noop
    }

    protected void copySettingsAndProfile(
            Path settings, Path profile, Path targetDir,
            Function<Properties, Object> customize)
            throws Exception {
        Properties settingsProps = new CamelCaseOrderedProperties();
        // the run settings are written in UTF-8 (see RunSettings)
        RuntimeUtil.loadProperties(settingsProps, settings, StandardCharsets.UTF_8);

        Properties profileProps = new CamelCaseOrderedProperties();
        if (Files.exists(profile)) {
            RuntimeUtil.loadProperties(profileProps, profile);
        } else if (sourceApplicationProperties != null) {
            // an application.properties given as a source file, from another directory than the profile
            RuntimeUtil.loadProperties(profileProps, sourceApplicationProperties);
        }
        // the run settings repeat some keys of the application.properties, such as camel.server.port
        Properties appProps = new CamelCaseOrderedProperties();
        appProps.putAll(profileProps);
        profileProps.putAll(settingsProps);
        prepareApplicationProperties(profileProps);
        Map<String, String> userValues = propertiesMap(request.applicationProperties);

        for (Map.Entry<Object, Object> entry : settingsProps.entrySet()) {
            String key = entry.getKey().toString();
            boolean skip = !key.startsWith("camel.main")
                    || "camel.main.routesCompileDirectory".equals(key)
                    || "camel.main.routesReloadEnabled".equals(key);
            if (skip && appProps.containsKey(key)) {
                // a key of the application.properties is kept, as a route may refer to it: {{camel.server.port}}
                // and a value given with --property overrides the one of the application.properties
                profileProps.put(key, userValues.getOrDefault(key, appProps.getProperty(key)));
            } else if (skip) {
                profileProps.remove(key);
            }
        }

        if (customize != null) {
            customize.apply(profileProps);
        }

        // include the Camel profile if set (so exported runtimes like Spring Boot and Quarkus know the profile).
        // Scope the implicit prod default to Quarkus' prod build profile: a plain camel.main.profile=prod would
        // disable the dev profile that Quarkus activates for mvn quarkus:dev.
        boolean hasProfileProperty = profileProps.containsKey("camel.main.profile")
                || (request.runtime == RuntimeType.quarkus && profileProps.containsKey("%prod.camel.main.profile"));
        if (request.profile != null && !hasProfileProperty) {
            if (request.profileDefaulted && request.runtime == RuntimeType.quarkus) {
                profileProps.put("%prod.camel.main.profile", request.profile);
            } else {
                profileProps.put("camel.main.profile", request.profile);
            }
        }

        StringBuilder content = new StringBuilder();
        for (Map.Entry<Object, Object> entry : profileProps.entrySet()) {
            String k = entry.getKey().toString();
            String v = entry.getValue().toString();

            boolean skip = k.startsWith("camel.jbang.") || k.startsWith("jkube.");
            if (skip) {
                continue;
            }

            // files are now loaded in classpath
            if (v.startsWith("file:")) {
                v = "classpath:" + v.substring(5);
            }
            if ("camel.main.routesIncludePattern".equals(k)) {
                // camel.main.routesIncludePattern should remove all .java as we use move them to regular src/main/java
                // camel.main.routesIncludePattern should remove all file: classpath: as we copy
                // them to src/main/resources/camel where camel autoload from
                String[] parts = v.split(",");
                v = Arrays.stream(parts)
                        .filter(n -> !n.endsWith(".java") && !n.startsWith("file:") && !n.startsWith("classpath:"))
                        .collect(Collectors.joining(","));
                if (request.routesFromSourceFiles && !routeLocations.isEmpty()) {
                    // camel run --dev: the routes load from the files that the route reload watches, rather than from
                    // their copies in camel/, else the reload of a changed file keeps the routes of its copy, and the
                    // routes clash on their ids (CAMEL-28398); the other routes, such as those from GitHub, stay
                    v = Stream.concat(routeLocations.stream(), Arrays.stream(v.split(",")).filter(n -> !n.isBlank()))
                            .collect(Collectors.joining(","));
                } else if (!v.isBlank() && copiesRoutesToCamelDir(parts)) {
                    // the routes that stay (such as those from GitHub) replace the default pattern of the runtime
                    // (classpath:camel/*), which loads the copies of the local routes: keep it (CAMEL-28578)
                    v = "classpath:camel/*," + v;
                }
            }
            if (!v.isBlank()) {
                String line = applicationPropertyLine(k, v);
                if (line != null && !line.isBlank()) {
                    content.append(line).append("\n");
                }
            }
        }

        // User properties
        Properties userProps = new CamelCaseOrderedProperties();
        userProps.putAll(propertiesMap(request.applicationProperties));
        for (Map.Entry<Object, Object> entryUserProp : userProps.entrySet()) {
            String uK = entryUserProp.getKey().toString();
            String uV = entryUserProp.getValue().toString();
            String line = applicationPropertyLine(uK, uV);
            // properties from the profile are already included so skip them
            if (profileProps.get(uK) == null && ObjectHelper.isNotEmpty(line)) {
                content.append(line).append("\n");
            }
        }

        // write all the properties, in the encoding of a properties file (ISO-8859-1), as the application.properties of
        // the export was read: its text is written back as it was, also UTF-8 text, which is read as ISO-8859-1
        Files.createDirectories(targetDir);
        Path appPropsPath = targetDir.resolve("application.properties");
        Files.writeString(appPropsPath, content.toString(), StandardCharsets.ISO_8859_1);
        // written by the export, so it must not become a link to a source file of the user in dev mode
        generatedFiles.add(appPropsPath.toAbsolutePath().normalize());
    }

    protected void prepareApplicationProperties(Properties properties) {
        // NOOP
    }

    protected Map<String, String> propertiesMap(String[]... propertySources) {
        return ExportHelper.propertiesMap(printer(), propertySources);
    }

    // Returns true if it has either an openapi spec or it uses contract-first DSL
    protected boolean hasOpenapi(Set<String> dependencies) {
        return request.openapi != null
                || dependencies.stream().anyMatch(s -> s.contains("mvn:org.apache.camel:camel-rest-openapi"));
    }

    protected Properties mapBuildProperties() {
        return ExportHelper.mapBuildProperties(request.buildProperties);
    }

    protected void copyMavenWrapper() throws Exception {
        Path wrapperPath = buildDir().resolve(".mvn/wrapper");
        Files.createDirectories(wrapperPath);
        // copy files
        Path mvnwPath = buildDir().resolve("mvnw");
        Path mvnwCmdPath = buildDir().resolve("mvnw.cmd");
        Path wrapperJarPath = wrapperPath.resolve("maven-wrapper.jar");
        Path wrapperPropsPath = wrapperPath.resolve("maven-wrapper.properties");

        try (InputStream is = Exporter.class.getClassLoader().getResourceAsStream("maven-wrapper/mvnw")) {
            Files.copy(is, mvnwPath, StandardCopyOption.REPLACE_EXISTING);
        }
        try (InputStream is = Exporter.class.getClassLoader().getResourceAsStream("maven-wrapper/mvnw.cmd")) {
            Files.copy(is, mvnwCmdPath, StandardCopyOption.REPLACE_EXISTING);
        }
        try (InputStream is = Exporter.class.getClassLoader().getResourceAsStream("maven-wrapper/maven-wrapper.jar")) {
            Files.copy(is, wrapperJarPath, StandardCopyOption.REPLACE_EXISTING);
        }
        try (InputStream is
                = Exporter.class.getClassLoader().getResourceAsStream("maven-wrapper/maven-wrapper.properties")) {
            Files.copy(is, wrapperPropsPath, StandardCopyOption.REPLACE_EXISTING);
        }

        // set execute file permission on mvnw/mvnw.cmd files
        FileUtil.setPosixFilePermissions(mvnwPath, "rwxr-xr-x");
        FileUtil.setPosixFilePermissions(mvnwCmdPath, "rwxr-xr-x");
    }

    protected void copyCamelWrapper() throws Exception {
        Path camelDir = buildDir().resolve(".camel");
        Files.createDirectories(camelDir);

        // write camel-wrapper.properties with the export's camel version
        String distributionUrl = "https://repo1.maven.org/maven2"
                                 + "/org/apache/camel/camel-launcher/"
                                 + request.camelVersion
                                 + "/camel-launcher-"
                                 + request.camelVersion
                                 + ".jar";
        String content = "camel.version=" + request.camelVersion + "\n"
                         + "distributionUrl=" + distributionUrl + "\n";
        Files.writeString(camelDir.resolve("camel-wrapper.properties"), content);

        // copy wrapper scripts
        Path camelPath = buildDir().resolve("camel");
        Path camelCmdPath = buildDir().resolve("camel.cmd");
        try (InputStream is = Exporter.class.getClassLoader().getResourceAsStream("camel-wrapper/camelw")) {
            Files.copy(is, camelPath, StandardCopyOption.REPLACE_EXISTING);
        }
        try (InputStream is = Exporter.class.getClassLoader().getResourceAsStream("camel-wrapper/camelw.cmd")) {
            Files.copy(is, camelCmdPath, StandardCopyOption.REPLACE_EXISTING);
        }

        // set execute file permission on camel/camel.cmd files
        FileUtil.setPosixFilePermissions(camelPath, "rwxr-xr-x");
        FileUtil.setPosixFilePermissions(camelCmdPath, "rwxr-xr-x");
    }

    /**
     * The line of a property in the application.properties of the exported project, escaped as a properties file needs
     * it (see {@link ExportHelper#propertyLine(String, String)}), or null to leave the property out.
     */
    protected String applicationPropertyLine(String key, String value) {
        return ExportHelper.propertyLine(key, value);
    }

    /**
     * The path that camel-cxf-platform-http serves the SOAP services of cxf consumers under (camel-main), which is
     * {@code cxf.path} on Spring Boot and {@code quarkus.cxf.path} on Quarkus.
     */
    protected static final String CXF_PATH = "camel.cxf.path";

    /**
     * Whether the key is the option of camel-cxf-platform-http that reads the X-Forwarded headers (camel-main).
     */
    protected static boolean isCxfUseXForwardedHeaders(String key) {
        return "camel.cxf.useXForwardedHeaders".equals(key) || "camel.cxf.use-x-forwarded-headers".equals(key);
    }

    /**
     * Gets the maven repositories
     *
     * @param  prop         settings
     * @param  camelVersion the camel version
     * @return              repositories or null if none are in use
     */
    protected String getMavenRepositories(Path settings, Properties prop, String camelVersion) throws Exception {
        Objects.requireNonNull(camelVersion, "camelVersion");
        Set<String> answer = new LinkedHashSet<>();

        String propRepositories = prop.getProperty(REPOS);
        if (propRepositories != null) {
            Collections.addAll(answer, propRepositories.split("\\s*,\\s*"));
        }

        // include apache snapshot repo if we use SNAPSHOT version of Camel
        if (camelVersion.endsWith("-SNAPSHOT")) {
            answer.add("https://repository.apache.org/content/groups/snapshots/");
        }

        // there may be additional extra repositories
        List<String> lines = RuntimeUtil.loadPropertiesLines(settings);
        for (String line : lines) {
            if (line.startsWith("repository=")) {
                String r = StringHelper.after(line, "repository=");
                answer.add(r);
            }
        }

        if (request.mavenResolver.repos() != null) {
            Collections.addAll(answer, request.mavenResolver.repos().split("\\s*,\\s*"));
        }

        // include the extra default repositories the downloads use (the camel.extra.repos system property unless the
        // request sets them)
        String extraRepos = request.mavenResolver.downloader().getExtraRepos();
        if (extraRepos != null && !extraRepos.isBlank()) {
            for (String r : extraRepos.split("\\s*,\\s*")) {
                if (!r.isBlank()) {
                    answer.add(r);
                }
            }
        }

        return answer.stream()
                .filter(item -> !item.isEmpty())
                .collect(Collectors.joining(","));
    }

    public static boolean hasModeline(Path settings) {
        try {
            List<String> lines = RuntimeUtil.loadPropertiesLines(settings);
            return lines.stream().anyMatch(l -> l.startsWith("modeline="));
        } catch (Exception e) {
            // ignore
        }
        return false;
    }

    public static int httpServerPort(Path settings) {
        try {
            List<String> lines = RuntimeUtil.loadPropertiesLines(settings);
            String port = lines.stream().filter(l -> l.startsWith("camel.server.port="))
                    .map(s -> StringHelper.after(s, "=")).findFirst().orElse("-1");
            return Integer.parseInt(port);
        } catch (Exception e) {
            // ignore
        }
        return -1;
    }

    /**
     * Whether the given camel-jbang setting (such as {@code camel.jbang.console}) is enabled in the run settings.
     */
    public static boolean settingsFlag(Path settings, String key) {
        try {
            List<String> lines = RuntimeUtil.loadPropertiesLines(settings);
            return lines.stream().anyMatch(l -> l.equals(key + "=true"));
        } catch (Exception e) {
            // ignore
        }
        return false;
    }

    /**
     * Whether the developer console ({@code --console}) settings go into the exported {@code application.properties}:
     * for {@code camel run} (the project is temporary), and for {@code --profile=dev} (the dev profile is flattened
     * into application.properties). Otherwise they go into {@code application-dev.properties}, so an exported project
     * only has the console when running with the dev profile.
     */
    protected boolean isConsoleInApplicationProperties() {
        return request.consoleForRun || "dev".equals(request.profile);
    }

    /**
     * Adds the given developer console settings to the exported project: either to the given
     * {@code application.properties} (see {@link #isConsoleInApplicationProperties()}), or else collected in
     * {@code devProfile} to be written to {@code application-dev.properties} by
     * {@link #writeDevProfileProperties(Path, Map)}. Settings that are already configured are kept.
     */
    protected void addConsoleProperties(Properties prop, Map<String, String> devProfile, Map<String, String> settings) {
        for (Map.Entry<String, String> entry : settings.entrySet()) {
            String key = entry.getKey();
            if (prop.containsKey(key) || prop.containsKey(StringHelper.camelCaseToDash(key))) {
                continue;
            }
            if (isConsoleInApplicationProperties()) {
                prop.put(key, entry.getValue());
            } else {
                devProfile.put(key, entry.getValue());
            }
        }
    }

    /**
     * Appends the given properties to {@code application-dev.properties} in the exported project (which is created if
     * it does not exist), skipping keys that the file already has.
     */
    protected void writeDevProfileProperties(Path srcResourcesDir, Map<String, String> devProfile) throws Exception {
        if (devProfile.isEmpty()) {
            return;
        }
        Path file = srcResourcesDir.resolve("application-dev.properties");
        Properties existing = new Properties();
        if (Files.exists(file)) {
            try (InputStream is = Files.newInputStream(file)) {
                existing.load(is);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : devProfile.entrySet()) {
            String key = entry.getKey();
            if (existing.containsKey(key) || existing.containsKey(StringHelper.camelCaseToDash(key))) {
                continue;
            }
            String line = applicationPropertyLine(key, entry.getValue());
            if (line != null && !line.isBlank()) {
                sb.append(line).append("\n");
            }
        }
        if (sb.isEmpty()) {
            return;
        }
        // in the encoding of a properties file, which keeps the bytes of the file as they are
        String content = Files.exists(file) ? Files.readString(file, StandardCharsets.ISO_8859_1) : "";
        if (!content.isEmpty() && !content.endsWith("\n")) {
            content += "\n";
        }
        content += "# developer console (--console), only for the dev profile\n" + sb;
        Files.writeString(file, content, StandardCharsets.ISO_8859_1);
    }

    public static String jibMavenPluginVersion(Path settings, Properties prop) {
        String answer = null;
        if (prop != null) {
            answer = prop.getProperty(JIB_MAVEN_PLUGIN_VERSION);
        }
        if (answer == null) {
            try {
                List<String> lines = RuntimeUtil.loadPropertiesLines(settings);
                answer = lines.stream().filter(l -> l.startsWith(JIB_MAVEN_PLUGIN_VERSION + "="))
                        .map(s -> StringHelper.after(s, "=")).findFirst().orElse(null);
            } catch (Exception e) {
                // ignore
            }
        }
        return answer != null ? answer : "3.5.2";
    }

    // This method is kept for backward compatibility with derived classes
    @Deprecated
    protected void safeCopy(File source, File target, boolean override) throws Exception {
        ExportHelper.safeCopy(source.toPath(), target.toPath(), override);
    }

    /**
     * Creates symbolic links for files that were deferred during the copy phase. This method should be called after
     * copying the build dir to exportDir and before deleting the build dir. A file whose link cannot be created, such
     * as on Windows without the privilege to create symbolic links, stays a copy, with one warning for all of them
     * (CAMEL-28391). A file that the export writes itself, such as the application.properties of the project, is never
     * replaced by a link, as it is not the source file, and the run may append to it (CAMEL-28407).
     *
     * @param buildDir  the temporary build directory
     * @param exportDir the final export directory
     */
    protected void createDeferredSymlinks(Path buildDir, Path exportDir) throws Exception {
        if (!request.symbolicLink || deferredSymlinks.isEmpty()) {
            return;
        }

        IOException failure = null;
        for (Map.Entry<Path, Path> entry : deferredSymlinks.entrySet()) {
            Path targetInBuildDir = entry.getKey();
            Path originalSource = entry.getValue();
            if (generatedFiles.contains(targetInBuildDir.toAbsolutePath().normalize())) {
                continue;
            }

            // Compute relative path from buildDir to target
            Path relativePath = buildDir.relativize(targetInBuildDir);

            // Create symlink in exportDir at same relative path
            Path linkInExportDir = exportDir.resolve(relativePath);

            // Create the symbolic link to the original source beside the copied file, and replace the copy only when that
            // worked, so the project keeps the file otherwise
            Path newLink = linkInExportDir.resolveSibling("." + linkInExportDir.getFileName() + ".link");
            try {
                // left by an export that was stopped before the move
                Files.deleteIfExists(newLink);
                createSymbolicLink(newLink, originalSource.toAbsolutePath());
                // in one step, as otherwise the copy is deleted first, and lost when the move fails
                Files.move(newLink, linkInExportDir, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.deleteIfExists(newLink);
                failure = e;
            }
        }
        if (failure != null) {
            // not the quiet printer, which drops warnings: camel run exports quietly
            outPrinter().printWarn("Cannot create symbolic links to the source files, so changes to them are not picked up"
                                   + " until the next run"
                                   + (FileUtil.isWindows() ? " (turn on the Developer Mode of Windows to allow them)" : "")
                                   + ": " + failure.getMessage());
        }

        deferredSymlinks.clear();
        generatedFiles.clear();
    }

    /**
     * Creates a symbolic link (tests override this to make it fail on any operating system).
     */
    void createSymbolicLink(Path link, Path source) throws IOException {
        Files.createSymbolicLink(link, source);
    }

    // This method is kept for backward compatibility with derived classes
    @Deprecated
    protected void safeCopy(InputStream source, File target) throws Exception {
        ExportHelper.safeCopy(source, target.toPath());
    }

    private static String determinePackageName(String content) {
        final Matcher matcher = PACKAGE_PATTERN.matcher(content);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * Normalize dependency expression. Basically replaces "camel-" based artifact names to use proper "camel:" prefix.
     *
     * @param  dependency to normalize.
     * @return            normalized dependency.
     */
    private static String normalizeDependency(String dependency) {
        if (dependency.startsWith("camel-quarkus-")) {
            return "camel:" + dependency.substring("camel-quarkus-".length());
        }

        if (dependency.startsWith("camel-quarkus:")) {
            return "camel:" + dependency.substring("camel-quarkus:".length());
        }

        if (dependency.startsWith("camel-")) {
            return "camel:" + dependency.substring("camel-".length());
        }

        return dependency;
    }

    protected MavenGav parseMavenGav(String dep) {
        MavenGav gav;
        if (dep.startsWith("lib:") && dep.endsWith(".jar")) {
            // lib:commons-lang3-3.12.0.jar, or lib:dir/commons-lang3-3.12.0.jar for a JAR in a directory
            String path = dep.substring(4);
            // scan inside JAR in META-INF/maven and find pom.properties file
            gav = parseLocalJar(path);
            if (gav == null) {
                // okay JAR was not maven build: the name of the file (not its directory) is the artifact and version
                String n = FileUtil.stripPath(path);
                n = n.substring(0, n.length() - 4);
                gav = new MavenGav();
                String v = "1.0";
                String a = n;
                int pos = n.lastIndexOf("-");
                if (pos != -1) {
                    a = n.substring(0, pos);
                    v = n.substring(pos + 1);
                }
                gav.setGroupId("local");
                gav.setArtifactId(a);
                gav.setVersion(v);
                gav.setPackaging("lib");
            }
        } else {
            gav = MavenGav.parseGav(dep);
        }
        return gav;
    }

    private MavenGav parseLocalJar(String file) {
        // the path of the JAR is relative to the current directory, as the run has it (see copyLocalLibDependencies)
        Path path = Paths.get(file);
        if (!Files.isRegularFile(path)) {
            path = request.baseDir.resolve(file);
        }
        if (!Files.isRegularFile(path)) {
            return null;
        }

        try (JarFile jf = new JarFile(path.toFile())) {
            Optional<JarEntry> je = jf.stream().filter(e -> e.getName().startsWith("META-INF/maven/")
                    && e.getName().endsWith("/pom.properties")).findFirst();
            if (je.isPresent()) {
                JarEntry e = je.get();
                try (InputStream is = jf.getInputStream(e)) {
                    Properties prop = new Properties();
                    prop.load(is);
                    MavenGav gav = new MavenGav();
                    gav.setGroupId(prop.getProperty("groupId"));
                    gav.setArtifactId(prop.getProperty("artifactId"));
                    gav.setVersion(prop.getProperty("version"));
                    gav.setPackaging("lib");
                    return gav;
                }
            }
        } catch (Exception e) {
            // ignore
        }

        return null;
    }

    protected void copyLocalLibDependencies(Set<String> deps) throws Exception {
        for (String d : deps) {
            if (d.startsWith("lib:")) {
                Path libDirPath = buildDir().resolve("lib");
                Files.createDirectories(libDirPath);
                String n = d.substring(4);
                Path sourcePath = Paths.get(n);
                // the name that the system path of the dependency in the pom.xml has (artifactId-version.jar), which
                // is not the name of the JAR when that is not artifactId-version.jar, nor when it is in a directory
                MavenGav gav = parseMavenGav(d);
                Path targetPath = libDirPath.resolve(gav.getArtifactId() + "-" + gav.getVersion() + ".jar");
                ExportHelper.safeCopy(sourcePath, targetPath, true);
            }
        }
    }

    protected void copyAgentDependencies(Set<String> deps) throws Exception {
        for (String d : deps) {
            if (d.startsWith("agent:")) {
                Path libDirPath = buildDir().resolve("agent");
                Files.createDirectories(libDirPath);
                String n = d.substring(6);
                MavenGav gav = MavenGav.parseGav(n);
                copyAgentLibDependencies(gav);
            }
        }
    }

    private void copyAgentLibDependencies(MavenGav gav) {
        try {
            List<MavenArtifact> artifacts = request.mavenResolver.downloader().resolveArtifacts(
                    List.of(gav.toString()), Set.of(), true, gav.getVersion().contains("SNAPSHOT"));
            for (MavenArtifact artifact : artifacts) {
                Path target = buildDir().resolve("agent").resolve(artifact.getFile().getName());
                if (Files.exists(target) || EXCLUDED_GROUP_IDS.contains(artifact.getGav().getGroupId())) {
                    continue;
                }
                Files.copy(artifact.getFile().toPath(), target);
            }
        } catch (MavenResolutionException e) {
            printer().printErr("Error resolving the artifact: " + gav + " due to: " + e.getMessage());
        } catch (IOException e) {
            printer().printErr("Error copying the artifact: " + gav + " due to: " + e.getMessage());
        }
    }

    /**
     * The types of the cluster services that are configured in the application.properties with
     * <tt>camel.cluster.type.option</tt>, such as kubernetes or jgroups-raft.
     */
    protected Set<String> clusterServiceTypes(Path profile) throws Exception {
        Properties prop = new CamelCaseOrderedProperties();
        if (profile != null && Files.exists(profile)) {
            RuntimeUtil.loadProperties(prop, profile);
        } else if (sourceApplicationProperties != null) {
            RuntimeUtil.loadProperties(prop, sourceApplicationProperties);
        }
        prop.putAll(propertiesMap(request.applicationProperties));
        Set<String> answer = new TreeSet<>();
        for (String key : prop.stringPropertyNames()) {
            String type = clusterServiceType(key);
            if (type != null) {
                answer.add(type);
            }
        }
        return answer;
    }

    /**
     * The type of the cluster service of a <tt>camel.cluster.type.option</tt> key, or <tt>null</tt> for another key.
     */
    static String clusterServiceType(String key) {
        String type = key.startsWith(CLUSTER_PREFIX) ? StringHelper.before(key.substring(CLUSTER_PREFIX.length()), ".") : null;
        // the keys can be in camel case, but the type is a name with dashes (jgroups-raft)
        return type != null ? StringHelper.camelCaseToDash(type) : null;
    }

    protected void copyApplicationPropertiesFiles(Path srcResourcesDir) throws Exception {
        try (Stream<Path> files = Files.list(request.baseDir)) {
            files.filter(p -> Files.isRegularFile(p))
                    .filter(p -> {
                        String fileName = p.getFileName().toString();
                        String ext = FileUtil.onlyExt(fileName);
                        String name = FileUtil.onlyName(fileName);
                        if (!"properties".equals(ext)) {
                            return false;
                        }
                        if (name.equals("application")) {
                            // skip generic as its handled specially
                            return false;
                        }
                        if (request.profile == null) {
                            // accept all kind of configuration files
                            return name.startsWith("application");
                        } else {
                            // only accept the configuration file that matches the profile
                            return name.equals("application-" + request.profile);
                        }
                    })
                    .forEach(p -> {
                        try {
                            ExportHelper.safeCopy(p, srcResourcesDir.resolve(p.getFileName()), true);
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    });
        } catch (IOException e) {
            printer().printErr("Error copying application properties due to: " + e.getMessage());
        }
    }

    // This method is kept for backward compatibility with derived classes
    @Deprecated
    protected void copyApplicationPropertiesFiles(File srcResourcesDir) throws Exception {
        copyApplicationPropertiesFiles(srcResourcesDir.toPath());
    }

    /**
     * The scheme of a file, such as classpath or github, or null for a file without scheme. A single letter is the
     * drive of a path on Windows (C:\work\route.camel.yaml), not a scheme (CAMEL-26912).
     */
    protected static String getScheme(String name) {
        return SourceScheme.getScheme(name);
    }

    /**
     * The exporters of the active plugins, looked up once per export (a plugin that cannot be linked is warned about
     * once).
     */
    protected Set<PluginExporter> pluginExporters() {
        if (pluginExporters == null) {
            pluginExporters = new LinkedHashSet<>(exportContext.getPlugins(request.mavenResolver.repos()).exporters());
        }
        return pluginExporters;
    }

    protected Printer outPrinter() {
        return exportContext.getPrinter();
    }

    protected Printer printer() {
        if (request.quiet) {
            if (quietPrinter == null) {
                quietPrinter = new Printer.QuietPrinter(exportContext.getPrinter());
            }
            return quietPrinter;
        }
        return exportContext.getPrinter();
    }

    protected String getProjectName() {
        return ProjectExporter.projectName(request.name, request.gav, request.files);
    }

    protected String getVersion() {
        return ProjectExporter.projectVersion(request.gav);
    }

    // Maven reproducible builds: https://maven.apache.org/guides/mini/guide-reproducible-builds.html
    protected String getBuildMavenProjectDate() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
    }

    // Copy the dockerfile into the same Maven project root directory.
    protected void copyDockerFiles(String buildDir) throws Exception {
        Path docker = Path.of(buildDir).resolve("src/main/docker");
        Files.createDirectories(docker);
        String[] ids = request.gav.split(":");

        Map<String, Object> model = new HashMap<>();
        model.put("ArtifactId", ids[1]);
        model.put("Version", ids[2]);
        model.put("AppJar", ids[1] + "-" + ids[2] + ".jar");

        String context = processDockerfileTemplate(getDockerfileTemplateName(), model);
        Files.writeString(docker.resolve("Dockerfile"), context);
    }

    // Process the Dockerfile template for the Java version, e.g. Dockerfile25.ftl for Java 25.
    protected String processDockerfileTemplate(String templateName, Map<String, Object> model) throws IOException {
        String ftlName = templateName + request.javaVersion + ".ftl";
        try {
            return TemplateHelper.processTemplate(ftlName, model);
        } catch (TemplateNotFoundException e) {
            // fallback to JDK 21 template (other errors, e.g. a malformed template, are not hidden by the fallback)
            String fallback = templateName + "21.ftl";
            printer().printf("No Dockerfile template for Java %s, falling back to Java 21 template%n", request.javaVersion);
            return TemplateHelper.processTemplate(fallback, model);
        }
    }

    protected String getDockerfileTemplateName() {
        return "Dockerfile";
    }

    // Copy the readme.md into the same Maven project root directory.
    protected void copyReadme(String buildDir, String appJar) throws Exception {
        String[] ids = request.gav.split(":");
        Map<String, Object> model = new HashMap<>();
        model.put("ArtifactId", ids[1]);
        model.put("Version", ids[2]);
        model.put("AppRuntimeJar", appJar);
        model.put("War", request.isWarPackaging());

        String context = TemplateHelper.processTemplate("readme.md.ftl", model);
        Files.writeString(Path.of(buildDir).resolve("readme.md"), context);

        copyAgents(buildDir);
    }

    // Copy the AGENTS.md into the same Maven project root directory to assist AI coding assistants.
    protected void copyAgents(String buildDir) throws Exception {
        String[] ids = request.gav.split(":");
        Map<String, Object> model = new HashMap<>();
        model.put("ArtifactId", ids[1]);

        String context = TemplateHelper.processTemplate("agents.md.ftl", model);
        Files.writeString(Path.of(buildDir).resolve("AGENTS.md"), context);
    }
}
