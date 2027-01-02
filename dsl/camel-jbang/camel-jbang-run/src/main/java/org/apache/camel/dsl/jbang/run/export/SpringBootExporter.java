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
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.dsl.jbang.run.common.CatalogLoader;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.RuntimeUtil;
import org.apache.camel.dsl.jbang.run.common.TemplateHelper;
import org.apache.camel.dsl.jbang.run.common.TomcatVersionHelper;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.model.ArtifactModel;
import org.apache.camel.util.CamelCaseOrderedProperties;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;

import static org.apache.camel.dsl.jbang.run.common.ExportHelper.exportPackageName;

/**
 * Exports to a Camel Spring Boot Maven project.
 */
class SpringBootExporter extends Exporter {

    // the cluster services that have a starter of their own, with the options that have another name than with Camel Main
    private static final Map<String, Map<String, String>> CLUSTER_SERVICE_OPTIONS = Map.of(
            "consul", Map.of(),
            "file", Map.of(),
            "infinispan", Map.of(),
            "jgroups-raft", Map.of(
                    "jgroupsClusterName", "jgroupsRaftClusterName",
                    "jgroupsConfig", "jgroupsRaftConfig"),
            "kubernetes", Map.of(
                    "namespace", "kubernetesNamespace",
                    "connectionTimeout", "connectionTimeoutMillis",
                    "kubernetesResourceName", "configMapName"),
            "zookeeper", Map.of(
                    "connectTimeout", "connectionTimeout"));

    SpringBootExporter(ExportRequest request, ExportContext context) {
        super(request, context);
        if (this.request.pomTemplateName == null) {
            this.request.pomTemplateName = "spring-boot-pom.ftl";
        }
    }

    @Override
    public Integer export() throws Exception {
        if (request.isWarPackaging()) {
            if (!"spring-boot-pom.ftl".equals(request.pomTemplateName)
                    && !"spring-boot-kubernetes-pom.ftl".equals(request.pomTemplateName)) {
                printer().printErr(
                        "Custom POM templates are not supported with --packaging=war. "
                                   + "WAR packaging requires the built-in Spring Boot POM template.");
                return 1;
            }

            String bootVersion = request.springBootVersion;
            if (!TomcatVersionHelper.supportsSpringBootVersion(bootVersion)) {
                printer().printErr(
                        "Tomcat export supports Spring Boot 3.x with Tomcat 10.1 "
                                   + "and Spring Boot 4.x with Tomcat 11. Unsupported Spring Boot version: "
                                   + bootVersion);
                return 1;
            }

            String camelSpringBootVersion = request.camelSpringBootVersion != null
                    ? request.camelSpringBootVersion
                    : request.camelVersion;

            // Keep the current Camel default for Spring Boot 4. For Spring Boot 3,
            // require an explicitly selected compatible Camel Spring Boot or Camel version.
            if (camelSpringBootVersion == null
                    && (bootVersion == null || !bootVersion.startsWith("3."))) {
                camelSpringBootVersion = RuntimeType.main.version();
            }
            String compatibilityError = TomcatVersionHelper.compatibilityError(
                    bootVersion, camelSpringBootVersion);
            if (compatibilityError != null) {
                printer().printErr(compatibilityError);
                return 1;
            }

            String tomcatVersion = TomcatVersionHelper.tomcatVersion(bootVersion);
            printer().println(
                    "Spring Boot WAR packaging targets Apache Tomcat " + tomcatVersion + ".");
            printer().println(
                    "Docker and Jib files are not generated for Spring Boot WAR exports.");
        }

        try {
            MavenGav.parseStrictGav(request.gav);
        } catch (IllegalArgumentException e) {
            printer().printErr("--gav must be in syntax: groupId:artifactId:version");
            return 1;
        }
        if (!canExportTo()) {
            return 1;
        }
        if (request.parentPom != null) {
            try {
                MavenGav.parseStrictGav(request.parentPom);
            } catch (IllegalArgumentException e) {
                printer().printErr("--parent-pom must be in syntax: groupId:artifactId:version");
                return 1;
            }
        }
        String[] ids = request.gav.split(":");

        request.baseDir = request.baseDir != null ? request.baseDir : Path.of(".");
        Path profile = request.baseDir.resolve("application.properties");

        // the settings file has information what to export
        boolean reused = isRunDataReused();
        Path settings = reused ? reuseRunData() : runSettingsFile();
        if (!reused) {
            // allow to automatic build
            printer().println("Generating fresh run data");
            int silent = runSilently(request.ignoreLoadingError, request.lazyBean, request.verbose);
            if (silent != 0) {
                return silent;
            }
        }

        // Never place TLS private keys or certificates inside the Tomcat webapps
        // directory. Externalize them and mount them outside webapps at runtime.
        if (request.isWarPackaging()
                && "spring-boot-kubernetes-pom.ftl".equals(request.pomTemplateName)) {
            String tlsFilesProperty = CamelJBangConstants.TLS_FILES + "=";
            boolean tlsFilesConfigured = RuntimeUtil.loadPropertiesLines(settings).stream()
                    .filter(line -> line.startsWith(tlsFilesProperty))
                    .map(line -> line.substring(tlsFilesProperty.length()))
                    .anyMatch(value -> !value.isBlank());
            if (tlsFilesConfigured) {
                printer().printErr(
                        "TLS files configured with " + CamelJBangConstants.TLS_FILES
                                   + " are not supported with --packaging=war for Kubernetes export. "
                                   + "Provision TLS material separately and mount it outside Tomcat webapps.");
                return 1;
            }
        }

        printer().println(
                (request.isWarPackaging()
                        ? "Exporting as Spring Boot WAR project to: "
                        : "Exporting as Spring Boot project to: ") + request.exportDir);

        // use a temporary work dir
        Path buildDir = buildDir();
        PathUtils.deleteDirectory(buildDir);
        Files.createDirectories(buildDir);

        Path srcJavaDirRoot = buildDir.resolve("src/main/java");
        String srcPackageName = exportPackageName(ids[0], ids[1], request.packageName);
        Path srcJavaDir;
        if (srcPackageName == null) {
            srcJavaDir = srcJavaDirRoot;
        } else {
            srcJavaDir = srcJavaDirRoot.resolve(srcPackageName.replace('.', File.separatorChar));
        }
        Files.createDirectories(srcJavaDir);
        Path srcResourcesDir = buildDir.resolve("src/main/resources");
        Files.createDirectories(srcResourcesDir);
        Path srcCamelResourcesDir = buildDir.resolve("src/main/resources/camel");
        Path srcKameletsResourcesDir = buildDir.resolve("src/main/resources/kamelets");
        // copy application properties files
        copyApplicationPropertiesFiles(srcResourcesDir);

        // copy source files
        copySourceFiles(settings, profile, srcJavaDirRoot, srcJavaDir,
                srcResourcesDir, srcCamelResourcesDir,
                srcKameletsResourcesDir, srcPackageName);

        // create main class
        createMainClassSource(srcJavaDir, srcPackageName, request.mainClassname);
        // gather dependencies
        final Set<String> deps = resolveDependencies(settings, profile);
        // copy local lib JARs
        copyLocalLibDependencies(deps);
        // copy from settings to profile
        Map<String, String> devProfile = new LinkedHashMap<>();
        copySettingsAndProfile(settings, profile, srcResourcesDir, prop -> {
            if (!hasModeline(settings)) {
                prop.remove("camel.main.modeline");
            }
            // ensure spring-boot keeps running if no HTTP server included
            boolean http = hasCamelArtifact(deps, "camel-platform-http")
                    || hasCamelArtifact(deps, "camel-platform-http-vertx");
            if (!http) {
                prop.put("camel.main.run-controller", "true");
            }
            // are we using http then enable embedded HTTP server (if not explicit configured already)
            if (!prop.containsKey("server.port")) {
                int port = httpServerPort(settings);
                if (port == -1 && http) {
                    port = 8080;
                }
                if (port != -1 && port != 8080) {
                    prop.put("server.port", port);
                }
            }
            if (!prop.containsKey("management.server.port")) {
                request.port = ExportHelper.httpManagementPort(settings);
                if (request.port != -1) {
                    prop.put("management.server.port", request.port);
                }
            }
            if (request.hawtio) {
                // spring boot needs these options configured to support hawtio
                prop.setProperty("management.endpoints.web.exposure.include",
                        exposeActuatorEndpoints(prop.getProperty("management.endpoints.web.exposure.include"),
                                "hawtio", "jolokia"));
                prop.setProperty("spring.jmx.enabled", "true");
                prop.setProperty("hawtio.authenticationEnabled", "false");
            }
            // developer console (--console) is the camel actuator endpoint (/actuator/camel)
            if (settingsFlag(settings, CamelJBangConstants.CONSOLE)) {
                addConsoleProperties(prop, devProfile, Map.of("camel.main.devConsoleEnabled", "true"));
                // the camel endpoint must be exposed, keeping what is already exposed as the profile replaces the
                // value. With --observe the starter exposes health and prometheus as its default, which an explicit
                // list would replace, so keep them too (the console is then at /observe/camel)
                String exposed = prop.getProperty("management.endpoints.web.exposure.include");
                if (exposed == null && request.observe) {
                    exposed = "health,prometheus";
                }
                exposed = exposeActuatorEndpoints(exposed, "camel");
                if (isConsoleInApplicationProperties()) {
                    prop.put("management.endpoints.web.exposure.include", exposed);
                } else {
                    devProfile.put("management.endpoints.web.exposure.include", exposed);
                }
            }
            return prop;
        });
        writeDevProfileProperties(srcResourcesDir, devProfile);
        createMavenPom(settings, profile, buildDir.resolve("pom.xml"), deps);
        if (request.mavenWrapper) {
            copyMavenWrapper();
        }
        if (request.camelWrapper) {
            copyCamelWrapper();
        }
        // Existing Docker and Jib templates are executable-JAR based.
        if (request.docker && !request.isWarPackaging()) {
            copyDockerFiles(buildDir.toString());
        }
        String appJar = "target" + File.separator + ids[1] + "-" + ids[2]
                        + (request.isWarPackaging() ? ".war" : ".jar");
        copyReadme(buildDir.toString(), appJar);
        if (cleanExportDir() != 0) {
            return 1;
        }
        // copy to export dir and remove work dir
        PathUtils.copyDirectory(buildDir, Paths.get(request.exportDir));
        createDeferredSymlinks(buildDir, Paths.get(request.exportDir));
        markExportDir();
        PathUtils.deleteDirectory(buildDir);

        return 0;
    }

    private void createMavenPom(Path settings, Path profile, Path pom, Set<String> deps) throws Exception {
        String[] ids = request.gav.split(":");

        Properties prop = new CamelCaseOrderedProperties();
        RuntimeUtil.loadProperties(prop, settings);
        String sbVersion = request.camelSpringBootVersion != null
                ? request.camelSpringBootVersion
                : (request.camelVersion == null ? RuntimeType.main.version() : request.camelVersion);
        String repos = getMavenRepositories(settings, prop, sbVersion);

        CamelCatalog catalog
                = CatalogLoader.loadSpringBootCatalog(repos, sbVersion, sbVersion, null, request.mavenResolver.download());
        if (ObjectHelper.isEmpty(request.camelVersion)) {
            request.camelVersion = catalog.getLoadedVersion();
        }
        if (ObjectHelper.isEmpty(request.camelVersion)) {
            request.camelVersion = VersionHelper.extractCamelVersion();
        }

        // Check if catalog provides a custom template (backward compatibility)
        // Also check old .tmpl name for catalogs that haven't been updated
        InputStream catalogTemplate = request.isWarPackaging()
                ? null : catalog.loadResource("camel-jbang", request.pomTemplateName);
        if (!request.isWarPackaging() && catalogTemplate == null) {
            catalogTemplate = catalog.loadResource(
                    "camel-jbang", request.pomTemplateName.replace(".ftl", ".tmpl"));
        }
        if (catalogTemplate != null) {
            // Catalog provides a custom template - use legacy regex-based processing
            String context = IOHelper.loadText(catalogTemplate);
            IOHelper.close(catalogTemplate);
            context = processLegacyPomTemplate(context, ids, repos, deps, catalog);
            IOHelper.writeText(context, Files.newOutputStream(pom));
            return;
        }

        // Build template data model
        List<Map<String, Object>> depList = buildSpringBootDependencyList(deps, catalog);

        Map<String, Object> model = new HashMap<>();
        model.put("GroupId", ids[0]);
        model.put("ArtifactId", ids[1]);
        model.put("Version", ids[2]);
        model.put("War", request.isWarPackaging());
        model.put("SpringBootWebStarter",
                request.springBootVersion != null
                        && VersionHelper.isGE(request.springBootVersion, "4.0.0")
                                ? "spring-boot-starter-webmvc"
                                : "spring-boot-starter-web");
        model.put("SpringBootVersion", request.springBootVersion);
        model.put("JavaVersion", request.javaVersion);
        // The built-in spring-boot-*.ftl templates pin the version via CamelSpringBootVersion on the
        // BOM import, and use CamelVersion only for a project with citrus-camel. Custom
        // pomTemplateName templates may need it too.
        model.put("CamelVersion", request.camelVersion);
        String csbVersion
                = Objects.requireNonNullElseGet(request.camelSpringBootVersion, () -> request.camelVersion);
        model.put("CamelSpringBootVersion", csbVersion);
        // camel-test-spring-junit6 was not managed by camel-spring-boot-bom before 4.19.0;
        // use camel-test-spring-junit5 for older versions so the BOM can manage the version.
        model.put("CamelTestSpringArtifactId",
                VersionHelper.isGE(csbVersion, "4.19.0") ? "camel-test-spring-junit6" : "camel-test-spring-junit5");
        model.put("ProjectBuildOutputTimestamp", this.getBuildMavenProjectDate());
        model.put("BuildProperties", formatBuildProperties());
        model.put("Repositories", buildRepositoryList(repos));
        model.put("Dependencies", depList);
        model.put("CitrusCamel", depList.stream().anyMatch(d -> Boolean.TRUE.equals(d.get("isCitrusCamel"))));
        model.put("JibMavenPluginVersion", jibMavenPluginVersion(settings, prop));
        enrichParentPom(model);

        String context = TemplateHelper.processTemplate(request.pomTemplateName, model);
        IOHelper.writeText(context, Files.newOutputStream(pom));
    }

    private List<Map<String, Object>> buildSpringBootDependencyList(Set<String> deps, CamelCatalog catalog) {
        List<MavenGav> gavs = new ArrayList<>();
        for (String dep : deps) {
            MavenGav gav = parseMavenGav(dep);
            String gid = gav.getGroupId();
            String aid = gav.getArtifactId();

            // transform to camel-spring-boot starter GAV
            if ("org.apache.camel".equals(gid)) {
                ArtifactModel<?> am = catalog.modelFromMavenGAV("org.apache.camel.springboot", aid + "-starter", null);
                if (am != null) {
                    gav.setGroupId(am.getGroupId());
                    gav.setArtifactId(am.getArtifactId());
                    gav.setVersion(null);
                } else {
                    gav.setVersion(request.camelVersion);
                }
            }
            if ("org.springframework.boot".equals(gid)) {
                gav.setVersion(null);
            }
            gavs.add(gav);
        }

        ExportHelper.removeDuplicateArtifacts(gavs);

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
            // citrus-camel has camel-spring as a direct dependency, and Maven would take it, and the JARs it needs, from
            // the test scope of citrus-camel and not from the Camel starter: the application would miss some of them
            dep.put("isCitrusCamel", isCitrusCamel(gav));
            result.add(dep);
        }
        return result;
    }

    /**
     * Legacy processing for catalog-provided templates that use {{ .Name }} syntax.
     * <p>
     * The values are inserted literally, never as a regular expression replacement, as they may hold {@code $} and
     * {@code \}, such as a dependency version {@code ${citrus.version}}.
     */
    String processLegacyPomTemplate(
            String context, String[] ids, String repos, Set<String> deps, CamelCatalog catalog) {
        context = context.replace("{{ .GroupId }}", ids[0]);
        context = context.replace("{{ .ArtifactId }}", ids[1]);
        context = context.replace("{{ .Version }}", ids[2]);
        context = context.replace("{{ .SpringBootVersion }}", request.springBootVersion);
        context = context.replace("{{ .JavaVersion }}", request.javaVersion);
        context = context.replace("{{ .CamelVersion }}", request.camelVersion);
        context = context.replace("{{ .CamelSpringBootVersion }}",
                Objects.requireNonNullElseGet(request.camelSpringBootVersion, () -> request.camelVersion));
        context = replaceFirstLiteral(context, "{{ .ProjectBuildOutputTimestamp }}", this.getBuildMavenProjectDate());
        context = replaceBuildProperties(context);

        if (repos == null || repos.isEmpty()) {
            context = replaceFirstLiteral(context, "{{ .MavenRepositories }}", "");
        } else {
            String s = legacyMavenRepositoriesAsPomXml(repos);
            context = replaceFirstLiteral(context, "{{ .MavenRepositories }}", s);
        }

        List<MavenGav> gavs = new ArrayList<>();
        for (String dep : deps) {
            MavenGav gav = parseMavenGav(dep);
            String gid = gav.getGroupId();
            String aid = gav.getArtifactId();
            if ("org.apache.camel".equals(gid)) {
                ArtifactModel<?> am = catalog.modelFromMavenGAV("org.apache.camel.springboot", aid + "-starter", null);
                if (am != null) {
                    gav.setGroupId(am.getGroupId());
                    gav.setArtifactId(am.getArtifactId());
                    gav.setVersion(null);
                } else {
                    gav.setVersion(request.camelVersion);
                }
            }
            if ("org.springframework.boot".equals(gid)) {
                gav.setVersion(null);
            }
            gavs.add(gav);
        }

        ExportHelper.removeDuplicateArtifacts(gavs);

        gavs.sort(ExportHelper.mavenGavComparator());

        StringBuilder sb = new StringBuilder();
        for (MavenGav gav : gavs) {
            sb.append("        <dependency>\n");
            sb.append("            <groupId>").append(gav.getGroupId()).append("</groupId>\n");
            sb.append("            <artifactId>").append(gav.getArtifactId()).append("</artifactId>\n");
            if (gav.getVersion() != null) {
                sb.append("            <version>").append(gav.getVersion()).append("</version>\n");
            }
            if (gav.getScope() != null) {
                sb.append("            <scope>").append(gav.getScope()).append("</scope>\n");
            }
            if ("lib".equals(gav.getPackaging())) {
                sb.append("            <scope>system</scope>\n");
                sb.append("            <systemPath>${project.basedir}/lib/").append(gav.getArtifactId()).append("-")
                        .append(gav.getVersion()).append(".jar</systemPath>\n");
            } else if ("camel-kamelets-utils".equals(gav.getArtifactId())) {
                sb.append("            <exclusions>\n");
                sb.append("                <exclusion>\n");
                sb.append("                    <groupId>org.apache.camel</groupId>\n");
                sb.append("                    <artifactId>*</artifactId>\n");
                sb.append("                </exclusion>\n");
                sb.append("            </exclusions>\n");
            }
            sb.append("        </dependency>\n");
        }
        context = replaceFirstLiteral(context, "{{ .CamelDependencies }}", sb.toString());
        return context;
    }

    private static boolean isCitrusCamel(MavenGav gav) {
        return "org.citrusframework".equals(gav.getGroupId()) && "citrus-camel".equals(gav.getArtifactId());
    }

    private static String replaceFirstLiteral(String context, String placeholder, String value) {
        return context.replaceFirst(Pattern.quote(placeholder), Matcher.quoteReplacement(value));
    }

    /**
     * Legacy method for backward compatibility with catalog-provided templates.
     */
    private static String legacyMavenRepositoriesAsPomXml(String repos) {
        List<Map<String, Object>> repoList = buildRepositoryList(repos);
        StringBuilder sb = new StringBuilder();
        sb.append("    <repositories>\n");
        for (Map<String, Object> r : repoList) {
            sb.append("        <repository>\n");
            sb.append("            <id>").append(r.get("id")).append("</id>\n");
            sb.append("            <url>").append(r.get("url")).append("</url>\n");
            if (Boolean.TRUE.equals(r.get("isSnapshot"))) {
                sb.append("            <releases>\n");
                sb.append("                <enabled>false</enabled>\n");
                sb.append("            </releases>\n");
                sb.append("            <snapshots>\n");
                sb.append("                <enabled>true</enabled>\n");
                sb.append("            </snapshots>\n");
            }
            sb.append("        </repository>\n");
        }
        sb.append("    </repositories>\n");
        sb.append("    <pluginRepositories>\n");
        for (Map<String, Object> r : repoList) {
            sb.append("        <pluginRepository>\n");
            sb.append("            <id>plugin-").append(r.get("id")).append("</id>\n");
            sb.append("            <url>").append(r.get("url")).append("</url>\n");
            if (Boolean.TRUE.equals(r.get("isSnapshot"))) {
                sb.append("            <releases>\n");
                sb.append("                <enabled>false</enabled>\n");
                sb.append("            </releases>\n");
                sb.append("            <snapshots>\n");
                sb.append("                <enabled>true</enabled>\n");
                sb.append("            </snapshots>\n");
            }
            sb.append("        </pluginRepository>\n");
        }
        sb.append("    </pluginRepositories>\n");
        return sb.toString();
    }

    @Override
    protected String getDockerfileTemplateName() {
        return "Dockerfile-spring-boot";
    }

    @Override
    protected Set<String> doResolveDependencies(Path settings, Path profile) throws Exception {
        Set<String> answer = super.doResolveDependencies(settings, profile);

        // remove out of the box dependencies
        answer.removeIf(s -> s.contains("camel-core"));
        // camel run serves a cxf consumer with camel-cxf-platform-http (camel-main); the runtime serves it with its
        // CXF starter or extension
        removeCamelArtifact(answer, "camel-cxf-platform-http");
        removeCamelMainHttpServer(answer, profile);

        boolean http = hasCamelArtifact(answer, "camel-platform-http")
                || hasCamelArtifact(answer, "camel-platform-http-vertx");
        if (hasOpenapi(answer) && !http) {
            // include http server if using openapi
            answer.add("mvn:org.apache.camel:camel-platform-http");
        }
        if (request.hawtio) {
            answer.add("mvn:org.apache.camel:camel-management");
            String hawtioArtifact = request.springBootVersion.startsWith("4.") ? "hawtio-springboot4" : "hawtio-springboot";
            answer.add("mvn:io.hawt:" + hawtioArtifact + ":" + request.hawtioVersion);
        }
        if (settingsFlag(settings, CamelJBangConstants.CONSOLE)) {
            // developer console (--console) as actuator endpoint (camel-console-starter)
            answer.add("mvn:org.apache.camel:camel-console");
            answer.add("mvn:org.apache.camel:camel-management");
        }
        if (hasClusterServiceStarters()) {
            // the starter of the component (such as camel-kubernetes-starter) does not set up its cluster service
            for (String type : clusterServiceTypes(profile)) {
                if (CLUSTER_SERVICE_OPTIONS.containsKey(type)) {
                    answer.add("mvn:org.apache.camel.springboot:camel-" + type + "-cluster-service-starter");
                }
            }
        }

        return answer;
    }

    /**
     * The value of {@code management.endpoints.web.exposure.include} with the given actuator endpoint ids added to the
     * ids that are already exposed (without duplicates).
     */
    static String exposeActuatorEndpoints(String exposed, String... ids) {
        Set<String> answer = new LinkedHashSet<>();
        if (exposed != null) {
            if (exposed.contains("*")) {
                // all endpoints are exposed already
                return exposed;
            }
            for (String id : exposed.split(",")) {
                if (!id.isBlank()) {
                    answer.add(id.trim());
                }
            }
        }
        answer.addAll(Arrays.asList(ids));
        return String.join(",", answer);
    }

    private void createMainClassSource(Path srcJavaDir, String packageName, String mainClassname) throws Exception {
        Map<String, Object> model = new HashMap<>();
        model.put("PackageName", packageName);
        model.put("MainClassname", mainClassname);
        model.put("War", request.isWarPackaging());
        if (!otherPackages.isEmpty()) {
            // Spring Boot scans the package of the main class only
            model.put("ScanPackages", Stream.concat(Stream.of(packageName), otherPackages.stream())
                    .map(pkg -> '"' + pkg + '"').collect(Collectors.joining(", ")));
        }

        String content = TemplateHelper.processTemplate("spring-boot-main.ftl", model);
        IOHelper.writeText(content, Files.newOutputStream(srcJavaDir.resolve(mainClassname + ".java")));
    }

    @Override
    protected void adjustJavaSourceFileLine(String line, OutputStream fos) throws Exception {
        if (line.startsWith("public class")
                && (line.contains("RouteBuilder") || line.contains("EndpointRouteBuilder"))) {
            fos.write("import org.springframework.stereotype.Component;\n\n"
                    .getBytes(StandardCharsets.UTF_8));
            fos.write("@Component\n".getBytes(StandardCharsets.UTF_8));
        }
    }

    private boolean hasClusterServiceStarters() {
        // before 4.6, the cluster services were in the starters of the components
        return request.camelSpringBootVersion == null || VersionHelper.isGE(request.camelSpringBootVersion, "4.6.0");
    }

    /**
     * The key on Spring Boot of an option of a cluster service, as a few have another name than with Camel Main.
     */
    private static String clusterServiceKey(String key) {
        String type = clusterServiceType(key);
        Map<String, String> renamed = type != null ? CLUSTER_SERVICE_OPTIONS.get(type) : null;
        if (renamed == null) {
            return key;
        }
        String option = StringHelper.after(key.substring(CLUSTER_PREFIX.length()), ".");
        option = renamed.getOrDefault(StringHelper.dashToCamelCase(option), option);
        if ("infinispan".equals(type) && !option.startsWith("remote.")) {
            option = "remote." + option;
        }
        return CLUSTER_PREFIX + type + "." + option;
    }

    @Override
    protected String applicationPropertyLine(String key, String value) {
        if (key.startsWith("camel.cxf.")) {
            // the options of camel-cxf-platform-http (camel-main) are those of the CXF servlet on Spring Boot
            if (CXF_PATH.equals(key)) {
                return super.applicationPropertyLine("cxf.path", value);
            }
            if (isCxfUseXForwardedHeaders(key)) {
                return super.applicationPropertyLine("cxf.servlet.init.use-x-forwarded-headers", value);
            }
            return null;
        }
        if (key.startsWith("camel.server.") || key.startsWith("camel.management.")) {
            // skip "camel.server." or "camel.management." as this is for camel-main only
            return null;
        }
        if (hasClusterServiceStarters()) {
            key = clusterServiceKey(key);
        }
        boolean camel44orOlder
                = request.camelSpringBootVersion != null && VersionHelper.isGE("4.4.0", request.camelSpringBootVersion);
        if (camel44orOlder) {
            // camel.main.x should be renamed to camel.springboot.x (for camel 4.4.x or older)
            if (key.startsWith("camel.main.")) {
                key = "camel.springboot." + key.substring(11);
            }
        }
        return super.applicationPropertyLine(key, value);
    }

}
