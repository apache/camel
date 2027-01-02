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

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Properties;

import org.apache.camel.dsl.jbang.run.RunPipeline;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.MavenResolver;
import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.common.QuarkusPlatform;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.RuntimeUtil;
import org.apache.camel.dsl.jbang.run.common.SourceScheme;
import org.apache.camel.util.CamelCaseOrderedProperties;
import org.apache.camel.util.FileUtil;

import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.CAMEL_SPRING_BOOT_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.CAMEL_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.CAMEL_WRAPPER;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.EXCLUDES;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.EXPORT_DIR;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.GAV;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.JAVA_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.KAMELETS_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.LOCAL_KAMELET_DIR;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.MAVEN_APACHE_SNAPSHOTS;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.MAVEN_CENTRAL_ENABLED;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.MAVEN_SETTINGS;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.MAVEN_SETTINGS_SECURITY;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.MAVEN_WRAPPER;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.OPEN_API;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.PARENT_POM;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.SPRING_BOOT_VERSION;

/**
 * Exports Camel files to a Maven project of Camel Main, Spring Boot or Quarkus: the Java API of camel export.
 *
 * <pre>
 * ExportRequest request = new ExportRequest();
 * request.files.add("hello.camel.yaml");
 * request.runtime = RuntimeType.main;
 * request.exportDir = "target/hello";
 * int exit = new ProjectExporter().export(request);
 * </pre>
 *
 * @since 4.24
 */
public class ProjectExporter {

    private final ExportContext context;

    public ProjectExporter() {
        this(new ExportContext());
    }

    public ProjectExporter(ExportContext context) {
        this.context = context;
    }

    public ExportContext getContext() {
        return context;
    }

    /**
     * Exports the project: {@link #prepare(ExportRequest) prepares} the request, gives it a default GAV when it has
     * none, and {@link #export(Path, ExportRequest) exports} it.
     *
     * @param  request the request, which is completed by the preparation
     * @return         0 when the project was exported, or the exit code of the failure
     */
    public int export(ExportRequest request) throws Exception {
        Path baseDir;
        try {
            baseDir = prepare(request);
        } catch (FileNotFoundException ex) {
            // as in export(Path, ExportRequest): on stderr, and exit 66
            printer().printErr(ex.getMessage());
            return RunPipeline.FILE_NOT_FOUND;
        }

        if (request.runtime == null) {
            printer().printErr("The runtime option must be specified");
            return 1;
        }

        if (request.gav == null) {
            String pn = projectName(request.name, request.gav, request.files);
            if (pn == null) {
                printer().printErr("Failed to resolve project name: Please provide --name, --gav or source file");
                return 1;
            }
            request.gav = "org.example.project:%s:%s".formatted(pn, projectVersion(request.gav));
        }

        return export(baseDir, request);
    }

    /**
     * Selects the profile for a CLI export after its source directory is known. The export profile selects the
     * profile-specific files and dependencies; camel.main.profile in application.properties remains a runtime setting
     * and is never overwritten by the implicit default. A placeholder or empty property is not guessed.
     *
     * @since 4.25
     */
    public static void configureProfile(ExportRequest request, Path baseDir) throws Exception {
        if (request.defaultProfile == null) {
            return;
        }

        if (!request.given("profile")) {
            Path applicationProperties = baseDir.resolve("application.properties");
            if (Files.isRegularFile(applicationProperties)) {
                Properties properties = new CamelCaseOrderedProperties();
                RuntimeUtil.loadProperties(properties, applicationProperties);
                boolean quarkus = request.runtime == RuntimeType.quarkus;
                if (!quarkus && request.runtime == null) {
                    String configuredRuntime = properties.getProperty(CamelJBangConstants.RUNTIME);
                    quarkus = configuredRuntime != null
                            && RuntimeType.fromValue(configuredRuntime).exportRuntime() == RuntimeType.quarkus;
                }
                String key = quarkus && properties.containsKey("%prod.camel.main.profile")
                        ? "%prod.camel.main.profile" : "camel.main.profile";
                if (properties.containsKey(key)) {
                    String configuredProfile = properties.getProperty(key);
                    if (configuredProfile == null || configuredProfile.isBlank()
                            || configuredProfile.contains("${") || configuredProfile.contains("{{")) {
                        request.profile = null;
                    } else {
                        request.profile = configuredProfile.trim();
                    }
                    request.defaultProfile = null;
                    return;
                }
            }
        }

        if ((request.profile == null || request.profile.isBlank()) && !request.given("profile")) {
            request.profile = request.defaultProfile;
            request.profileDefaulted = true;
        }
        request.defaultProfile = null;
    }

    /**
     * Prepares the request: a single directory as the file to export is the directory of the files to export, the
     * application.properties (and the one of the profile) of that directory are included, and the options they
     * configure are set on the request. System properties are not read: the caller sets what they configure on the
     * request (camel export does so after the preparation).
     *
     * @param  request the request, which is completed
     * @return         the base directory of the files to export
     */
    public Path prepare(ExportRequest request) throws Exception {
        Path baseDir = request.baseDir != null ? request.baseDir : Path.of(".");

        // expand wildcards before the project name is taken from the first file (otherwise the artifactId becomes *)
        ExportHelper.expandWildcards(request.files);
        PathUtils.removeFilePrefix(request.files);

        // special if user type: camel run . or camel run dirName
        String dir = PathUtils.singleDirectory(request.files);
        if (dir != null) {
            baseDir = Path.of(dir);
            ExportHelper.dirToFiles(dir, request.files);
            if (request.files.isEmpty()) {
                throw new FileNotFoundException("No files found in directory: " + dir);
            }
        }

        // the export of a directory that was last run has the application properties of that directory
        Path lastRun = LastRun.directory(request);
        if (lastRun != null) {
            baseDir = lastRun;
        }

        // Resolve the profile before detecting routes or adding profile-specific properties files.
        configureProfile(request, baseDir);

        // without files the export finds them itself (what was last run, or the files of the directory), and the property
        // files are not the files to export, unless they name the routes
        boolean detectFiles = request.files.isEmpty() && !hasRoutesIncludePattern(baseDir, request.profile);

        // auto-detect application.properties and include it
        if (!detectFiles) {
            String name = baseDir.resolve("application.properties").toString();
            if (Files.exists(Paths.get(name)) && !request.files.contains(name)) {
                request.files.add(name);
            }
        }
        if (request.profile != null && !detectFiles) {
            // need to include profile application properties if exists
            String name = baseDir.resolve("application-" + request.profile + ".properties").toString();
            if (Files.exists(Paths.get(name)) && !request.files.contains(name)) {
                request.files.add(name);
            }
        }

        // application.properties
        doLoadAndInitProfileProperties(request, baseDir.resolve("application.properties"));
        if (request.profile != null) {
            // override from profile specific configuration
            doLoadAndInitProfileProperties(request, baseDir.resolve("application-" + request.profile + ".properties"));
        }

        return baseDir;
    }

    /**
     * Whether application.properties, or the one of the profile, in the directory names the routes to load
     * (camel.main.routesIncludePattern).
     */
    public static boolean hasRoutesIncludePattern(Path baseDir, String profile) throws IOException {
        Properties prop = new CamelCaseOrderedProperties();
        for (String name : List.of("application.properties", "application-" + profile + ".properties")) {
            Path file = baseDir.resolve(name);
            if (Files.exists(file)) {
                RuntimeUtil.loadProperties(prop, file);
            }
        }
        return prop.containsKey("camel.main.routesIncludePattern");
    }

    /**
     * Exports the prepared request to the project of its runtime.
     *
     * @param  baseDir the base directory of the files to export
     * @param  request the prepared request, which must have a runtime and a GAV
     * @return         0 when the project was exported, or the exit code of the failure
     */
    public int export(Path baseDir, ExportRequest request) throws Exception {
        if (request.runtime == null) {
            printer().printErr("The runtime option must be specified");
            return 1;
        }

        String packagingError = request.packagingError();
        if (packagingError != null) {
            printer().printErr(packagingError);
            return 1;
        }

        try {
            ExportHelper.expandWildcards(request.files);
            PathUtils.removeFilePrefix(request.files);
            verifyExportFiles(request.files);
        } catch (FileNotFoundException ex) {
            // as camel run: on stderr, and exit 66; it was on stdout, with exit 1 (CAMEL-26931)
            printer().printErr(ex.getMessage());
            return RunPipeline.FILE_NOT_FOUND;
        }

        ExportRequest copy = new ExportRequest(request);
        copy.baseDir = baseDir;
        Exporter exporter = createExporter(copy);
        if (exporter == null) {
            printer().printErr("Unknown runtime: " + request.runtime);
            return 1;
        }
        // one export at a time in a work directory: the .camel-jbang directory is shared by the exports of the current
        // directory, and an export without files reuses the run data that the last run or export left there
        try (WorkDirLock lock = WorkDirLock.acquire(copy.workDir, printer())) {
            return exporter.export();
        } catch (ExportException e) {
            printer().printErr(e.getMessage());
            return 1;
        }
    }

    /**
     * The exporter of the runtime of the request, or null for a runtime that cannot be exported to.
     */
    Exporter createExporter(ExportRequest request) {
        return switch (request.runtime) {
            case springBoot -> new SpringBootExporter(request, context);
            case quarkus -> new QuarkusExporter(request, context);
            case main -> new CamelMainExporter(request, context);
            default -> null;
        };
    }

    /**
     * The name of the project: the given name, else the artifactId of the GAV, else the name of the first file.
     */
    public static String projectName(String name, String gav, List<String> files) {
        if (name != null) {
            return name;
        }

        if (gav != null) {
            String[] ids = gav.split(":");
            if (ids.length > 1) {
                return ids[1]; // artifactId
            }
        }

        if (files != null && !files.isEmpty()) {
            return FileUtil.onlyName(SourceScheme.onlyName(files.get(0)));
        }

        return null;
    }

    /**
     * The version of the project: the version of the GAV, else 1.0-SNAPSHOT.
     */
    public static String projectVersion(String gav) {
        if (gav != null) {
            String[] ids = gav.split(":");
            if (ids.length > 2) {
                return ids[2]; // g:a:v version
            }
        }

        return "1.0-SNAPSHOT";
    }

    private Printer printer() {
        return context.getPrinter();
    }

    private static void verifyExportFiles(List<String> files) throws FileNotFoundException {
        for (var fn : files) {
            if (SourceScheme.getScheme(fn) == null || fn.startsWith("file:")) {
                fn = PathUtils.withoutFilePrefix(fn);
                if (!Files.exists(Paths.get(fn))) {
                    throw new FileNotFoundException("Path does not exist: " + fn);
                }
            }
        }
    }

    /**
     * Configures the request with what the properties file sets. An option given on the command line wins over the file
     * (CAMEL-28004), as for camel run (CAMEL-26930).
     */
    private static void doLoadAndInitProfileProperties(ExportRequest request, Path path) throws Exception {
        if (Files.exists(path)) {
            Properties props = new CamelCaseOrderedProperties();
            RuntimeUtil.loadProperties(props, path);
            // read runtime and gav from profile if not configured
            String rt = props.getProperty(CamelJBangConstants.RUNTIME);
            if (rt != null && !request.given("runtime")) {
                request.runtime = RuntimeType.fromValue(rt).exportRuntime();
            }
            request.gav = value(request, "gav", props, GAV, request.gav);
            request.parentPom = value(request, "parent-pom", props, PARENT_POM, request.parentPom);
            // allow configuring versions from profile
            request.javaVersion = value(request, "java-version", props, JAVA_VERSION, request.javaVersion);
            request.camelVersion = value(request, "camel-version", props, CAMEL_VERSION, request.camelVersion);
            request.kameletsVersion = value(request, "kamelets-version", props, KAMELETS_VERSION, request.kameletsVersion);
            request.localKameletDir = value(request, "local-kamelet-dir", props, LOCAL_KAMELET_DIR, request.localKameletDir);
            request.quarkusPlatform = QuarkusPlatform.of(props, request.quarkusPlatform);
            request.camelSpringBootVersion = value(request, "camel-spring-boot-version", props, CAMEL_SPRING_BOOT_VERSION,
                    request.camelSpringBootVersion);
            request.springBootVersion
                    = value(request, "spring-boot-version", props, SPRING_BOOT_VERSION, request.springBootVersion);
            request.mavenWrapper = "true".equals(
                    value(request, "maven-wrapper", props, MAVEN_WRAPPER, request.mavenWrapper ? "true" : "false"));
            request.camelWrapper = "true".equals(
                    value(request, "camel-wrapper", props, CAMEL_WRAPPER, request.camelWrapper ? "true" : "false"));
            request.exportDir = value(request, "dir", props, EXPORT_DIR, request.exportDir);
            request.openapi = value(request, "open-api", props, OPEN_API, request.openapi);
            request.mavenResolver = MavenResolver.of(props, request.mavenResolver);
            request.mavenSettings = value(request, "maven-settings", props, MAVEN_SETTINGS, request.mavenSettings);
            request.mavenSettingsSecurity = value(request, "maven-settings-security", props, MAVEN_SETTINGS_SECURITY,
                    request.mavenSettingsSecurity);
            request.mavenCentralEnabled = "true".equals(value(request, "maven-central-enabled", props,
                    MAVEN_CENTRAL_ENABLED, request.mavenCentralEnabled ? "true" : "false"));
            request.mavenApacheSnapshotEnabled = "true".equals(value(request, "maven-apache-snapshot-enabled", props,
                    MAVEN_APACHE_SNAPSHOTS, request.mavenApacheSnapshotEnabled ? "true" : "false"));
            if (!request.given("exclude")) {
                request.excludes = RuntimeUtil.getCommaSeparatedPropertyAsList(props, EXCLUDES, request.excludes);
            }
        }
    }

    /**
     * The value of the option when it is given on the command line, else the value of the file, else the default.
     */
    static String value(ExportRequest request, String option, Properties props, String key, String value) {
        return request.given(option) ? value : props.getProperty(key, value);
    }
}
