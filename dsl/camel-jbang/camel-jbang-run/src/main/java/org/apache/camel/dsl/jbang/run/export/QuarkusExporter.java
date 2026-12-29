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
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Collectors;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import org.w3c.dom.Document;

import org.xml.sax.SAXException;

import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.dsl.jbang.run.common.QuarkusHelper;
import org.apache.camel.dsl.jbang.run.common.QuarkusHelper.QuarkusPlatformBom;
import org.apache.camel.dsl.jbang.run.common.RuntimeUtil;
import org.apache.camel.dsl.jbang.run.common.TemplateHelper;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.dsl.jbang.run.common.XmlHelper;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.util.CamelCaseOrderedProperties;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.StringHelper;

import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.CLASSPATH_FILES;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.CONSOLE;
import static org.apache.camel.dsl.jbang.run.common.ExportHelper.exportPackageName;

/**
 * Exports to a Camel Quarkus Maven project.
 */
class QuarkusExporter extends Exporter {

    private QuarkusPlatformBom quarkusCamelBom;

    QuarkusExporter(ExportRequest request, ExportContext context) {
        super(request, context);
        if (this.request.pomTemplateName == null) {
            this.request.pomTemplateName = "quarkus-pom.ftl";
        }
    }

    @Override
    public Integer export() throws Exception {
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
        Path settings = runSettingsFile();
        if (request.mavenResolver.fresh() || !request.files.isEmpty() || !Files.exists(settings)) {
            // allow to automatic build
            printer().println("Generating fresh run data");
            int silent = runSilently(request.ignoreLoadingError, request.lazyBean, request.verbose);
            if (silent != 0) {
                return silent;
            }
        } else {
            printer().println("Reusing existing run data");
        }

        printer().println("Exporting as Quarkus project to: " + request.exportDir);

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
        // copy source files
        copySourceFiles(settings, profile, srcJavaDirRoot, srcJavaDir,
                srcResourcesDir, srcCamelResourcesDir,
                srcKameletsResourcesDir, srcPackageName);
        // copy from settings to profile
        Map<String, String> devProfile = new LinkedHashMap<>();
        copySettingsAndProfile(settings, profile, srcResourcesDir, prop -> {
            if (!hasModeline(settings)) {
                prop.remove("camel.main.modeline");
            }
            // are we using http then enable embedded HTTP server (if not explicit configured already)
            if (!prop.containsKey("quarkus.http.port")) {
                int port = httpServerPort(settings);
                if (port == -1) {
                    port = 8080;
                }
                if (port != 8080) {
                    prop.put("quarkus.http.port", port);
                }
            }
            if (!prop.containsKey("quarkus.management.port")) {
                request.port = ExportHelper.httpManagementPort(settings);
                if (request.port != -1) {
                    prop.put("quarkus.management.port", request.port);
                }
            }
            if (request.hawtio) {
                prop.setProperty("quarkus.hawtio.authenticationEnabled", "false");
            }
            // developer console (--console) is the camel-quarkus-console extension (/q/camel/dev-console), which
            // only exposes the console in dev and test mode (quarkus.camel.console.exposure-mode) so an exported
            // project has no console in prod mode (camel run sets the exposure mode for its temporary project)
            if (settingsFlag(settings, CONSOLE)) {
                addConsoleProperties(prop, devProfile, Map.of("camel.main.devConsoleEnabled", "true"));
            }
            return prop;
        });
        writeDevProfileProperties(srcResourcesDir, devProfile);
        // copy docker files
        if (request.docker) {
            copyDockerFiles(buildDir.toString());
        }
        String appJar;
        if ("fast-jar".equals(request.quarkusPackageType)) {
            appJar = "target" + File.separator + "quarkus-app" + File.separator + "quarkus-run.jar";
        } else {
            appJar = "target" + File.separator + ids[1] + "-" + ids[2] + ".jar";
        }
        copyReadme(buildDir.toString(), appJar);
        // gather dependencies
        Set<String> deps = resolveDependencies(settings, profile);
        // copy local lib JARs
        copyLocalLibDependencies(deps);
        createMavenPom(settings, buildDir.resolve("pom.xml"), deps);
        if (request.mavenWrapper) {
            copyMavenWrapper();
        }
        if (request.camelWrapper) {
            copyCamelWrapper();
        }

        if (cleanExportDir() != 0) {
            return 1;
        }
        // copy to export dir and remove work dir
        PathUtils.copyDirectory(buildDir, Path.of(request.exportDir));
        createDeferredSymlinks(buildDir, Path.of(request.exportDir));
        markExportDir();
        PathUtils.deleteDirectory(buildDir);

        return 0;
    }

    @Override
    protected void prepareApplicationProperties(Properties properties) {
        super.prepareApplicationProperties(properties);
        // quarkus native compilation only works if we specify each resource explicit

        StringJoiner sj = new StringJoiner(",");
        StringJoiner sj2 = new StringJoiner(",");
        for (Map.Entry<Object, Object> entry : properties.entrySet()) {
            String k = entry.getKey().toString();
            String v = entry.getValue().toString();

            if ("camel.main.routesIncludePattern".equals(k)) {
                v = Arrays.stream(v.split(","))
                        .filter(d -> !d.endsWith(".java")) // skip .java as they are in the src/main/java folder
                        .map(QuarkusExporter::stripPath) // remove scheme and routes are in camel sub-folder
                        .map(s -> {
                            if (s.endsWith("kamelet.yaml")) {
                                return "kamelets/" + s;
                            } else {
                                return "camel/" + s;
                            }
                        })
                        .collect(Collectors.joining(","));
                sj.add(v);
            }
            // extra classpath files
            if (CLASSPATH_FILES.equals(k)) {
                v = Arrays.stream(v.split(","))
                        .filter(d -> !d.endsWith(".jar")) // skip local lib JARs
                        .map(QuarkusExporter::stripPath) // remove scheme
                        .collect(Collectors.joining(","));
                sj2.add(v);
            }
        }

        // the resources that keep their folder
        folderResources.forEach(sj2::add);

        String routes = sj.length() > 0 ? sj.toString() : null;
        String extra = sj2.length() > 0 ? sj2.toString() : null;

        if (routes != null || extra != null) {
            sj = new StringJoiner(",");
            String e = properties.getProperty("quarkus.native.resources.includes");
            if (e != null) {
                sj.add(e);
            }
            if (routes != null) {
                sj.add(routes);
            }
            if (extra != null) {
                sj.add(extra);
            }
            if (extra != null || VersionHelper.isLE(getQuarkusCamelBom().version(), "3.21.0")) {
                // quarkus 3.21 or older need to have quarkus.native.resources.includes configured
                if (sj.length() > 0) {
                    properties.setProperty("quarkus.native.resources.includes", sj.toString());
                }
            }
        }

        // CAMEL-20911 workaround due to a bug in CEQ 3.11 and 3.12
        if (VersionHelper.isBetween(getQuarkusCamelBom().version(), "3.11.0", "3.13.0")) {
            if (!properties.containsKey("quarkus.camel.openapi.codegen.model-package")) {
                properties.put("quarkus.camel.openapi.codegen.model-package", "org.apache.camel.quarkus");
            }
        }
    }

    private QuarkusPlatformBom getQuarkusCamelBom() {
        if (quarkusCamelBom == null) {
            // resolve Quarkus platform version from registry (when download is true)
            quarkusCamelBom = request.quarkusPlatform.resolve(
                    request.camelVersion,
                    request.mavenResolver.downloader()::resolveArtifact,
                    request.mavenResolver.download(),
                    request.mavenResolver.fresh());
        }
        return quarkusCamelBom;
    }

    private static String stripPath(String fileName) {
        if (fileName.contains(":")) {
            fileName = StringHelper.after(fileName, ":");
        }
        fileName = FileUtil.stripPath(fileName);
        return fileName;
    }

    private void replaceQuarkusDependencies(List<MavenGav> gavs) {
        // load information about dependencies that should be replaced
        Map<MavenGav, MavenGav> replace = new HashMap<>();
        try {
            InputStream is = QuarkusExporter.class.getClassLoader().getResourceAsStream("quarkus-dependencies.properties");
            if (is != null) {
                Properties prop = new Properties();
                prop.load(is);
                for (String k : prop.stringPropertyNames()) {
                    String v = prop.getProperty(k);
                    MavenGav from = parseMavenGav(k);
                    MavenGav to = parseMavenGav(v);
                    if (from != null && to != null) {
                        replace.put(from, to);
                    }
                }
            }
        } catch (Exception e) {
            // ignore
        }

        // find and replace dependencies from the pom JARs
        for (MavenGav gav : gavs) {
            replace.keySet().stream().filter(q -> compareGav(q, gav)).findFirst().ifPresent(q -> {
                MavenGav to = replace.get(q);
                gav.setGroupId(to.getGroupId());
                gav.setArtifactId(to.getArtifactId());
                gav.setVersion(to.getVersion());
                gav.setScope(to.getScope());
            });
        }
    }

    @Override
    protected String applicationPropertyLine(String key, String value) {
        if (key.startsWith("camel.cxf.")) {
            // the options of camel-cxf-platform-http (camel-main) are those of the CXF extension and the HTTP server of
            // Quarkus
            if (CXF_PATH.equals(key)) {
                return super.applicationPropertyLine("quarkus.cxf.path", value);
            }
            if (isCxfUseXForwardedHeaders(key)) {
                return super.applicationPropertyLine("quarkus.http.proxy.proxy-address-forwarding", value) + "\n"
                       + super.applicationPropertyLine("quarkus.http.proxy.enable-forwarded-host", value);
            }
            return null;
        }
        if (key.startsWith("camel.server.") || key.startsWith("camel.management.")) {
            // skip "camel.server." or "camel.management." as this is for camel-main only
            return null;
        }
        if (key.startsWith("camel.")) {
            // quarkus use dash cased properties and lets turn camel into dash as well
            key = StringHelper.camelCaseToDash(key);
        } else if (key.startsWith("quarkus.") && !key.startsWith("quarkus.hawtio.")) {
            // only the option names, not the names chosen by the user (skip hawtio)
            key = dashQuarkusOptionNames(key);
        }
        return super.applicationPropertyLine(key, value);
    }

    /**
     * Turns the camel cased option names in a quarkus property key into dash case. A segment of the key is an option
     * name in camel case when it starts with a lower-case letter and has an upper-case letter. Quoted segments and
     * segments that start with an upper-case letter are names chosen by the user, such as log categories, datasource
     * names or map keys, which quarkus takes as they are.
     */
    static String dashQuarkusOptionNames(String key) {
        StringBuilder answer = new StringBuilder(key.length() + 8);
        StringBuilder segment = new StringBuilder();
        boolean quoted = false;
        for (char ch : key.toCharArray()) {
            if (ch == '"') {
                quoted = !quoted;
            }
            if (ch == '.' && !quoted) {
                answer.append(dashOptionName(segment.toString())).append(ch);
                segment.setLength(0);
            } else {
                segment.append(ch);
            }
        }
        answer.append(dashOptionName(segment.toString()));
        return answer.toString();
    }

    private static String dashOptionName(String segment) {
        if (!segment.isEmpty() && Character.isLowerCase(segment.charAt(0))
                && segment.chars().anyMatch(Character::isUpperCase)) {
            return StringHelper.camelCaseToDash(segment);
        }
        return segment;
    }

    @Override
    protected void copyDockerFiles(String buildDir) throws Exception {
        Path dockerSrc = Path.of(buildDir).resolve("src/main/docker");
        if ("uber-jar".equals(request.quarkusPackageType)) {
            super.copyDockerFiles(buildDir);
        } else {
            Files.createDirectories(dockerSrc);
            String context = processDockerfileTemplate("Dockerfile-quarkus", Map.of());
            Files.writeString(dockerSrc.resolve("Dockerfile"), context);
        }

        // Create Dockerfile.jvm to satisfy Quarkus container build tooling defaults if users choose to use it
        if (Files.exists(dockerSrc.resolve("Dockerfile"))) {
            Files.copy(dockerSrc.resolve("Dockerfile"), dockerSrc.resolve("Dockerfile.jvm"),
                    StandardCopyOption.REPLACE_EXISTING);
        }

        // Quarkus-specific Dockerfiles for native builds
        for (String dockerfile : List.of("Dockerfile.native", "Dockerfile.native-micro")) {
            try (InputStream is
                    = QuarkusExporter.class.getClassLoader().getResourceAsStream("quarkus-docker/" + dockerfile)) {
                if (is != null) {
                    PathUtils.copyFromStream(is, dockerSrc.resolve(dockerfile), false);
                }
            }
        }
    }

    @Override
    protected void copyReadme(String buildDir, String appJar) throws Exception {
        String[] ids = request.gav.split(":");
        Map<String, Object> model = new HashMap<>();
        model.put("ArtifactId", ids[1]);
        model.put("Version", ids[2]);
        model.put("AppRuntimeJar", appJar);

        String context = TemplateHelper.processTemplate("readme.native.md.ftl", model);
        Files.writeString(Path.of(buildDir).resolve("readme.md"), context);

        copyAgents(buildDir);
    }

    private void createMavenPom(Path settings, Path pom, Set<String> deps) throws Exception {
        String[] ids = request.gav.split(":");

        Properties prop = new CamelCaseOrderedProperties();
        RuntimeUtil.loadProperties(prop, settings);
        // quarkus controls the camel version

        final QuarkusPlatformBom plfBom = getQuarkusCamelBom();
        MavenGav quarkusCamelBom = plfBom.quarkusCamelBom();
        String repos = getMavenRepositories(settings, prop, quarkusCamelBom.getVersion());

        if (request.camelVersion == null) {
            request.camelVersion = plfBom.camelVersion();
        }

        // Build template data model
        List<Map<String, Object>> depList = buildQuarkusDependencyList(deps, givenQuarkusDependencies(prop), quarkusCamelBom);

        Map<String, Object> model = new HashMap<>();
        model.put("GroupId", ids[0]);
        model.put("ArtifactId", ids[1]);
        model.put("Version", ids[2]);
        model.put("QuarkusGroupId", quarkusCamelBom.getGroupId());
        model.put("QuarkusArtifactId", quarkusCamelBom.getArtifactId());
        model.put("QuarkusVersion", quarkusCamelBom.getVersion());
        model.put("UseQuarkusJunit", VersionHelper.isGE(quarkusCamelBom.getVersion(), "3.31.0"));
        model.put("QuarkusPackageType", request.quarkusPackageType);
        model.put("JavaVersion", request.javaVersion);
        model.put("ProjectBuildOutputTimestamp", this.getBuildMavenProjectDate());
        model.put("BuildProperties", formatBuildProperties());
        model.put("Repositories", buildRepositoryList(repos));
        model.put("Dependencies", depList);
        model.put("JibMavenPluginVersion", jibMavenPluginVersion(settings, prop));
        enrichParentPom(model);

        String context = TemplateHelper.processTemplate(request.pomTemplateName, model);
        Files.writeString(pom, context);
    }

    /**
     * The io.quarkus dependencies that the user gave with a version, as artifactId:version: the ones of this export
     * (--dep), and the ones of the run whose data is used (camel.jbang.dependencies of the run settings, which has the
     * dependencies of --dep and of application.properties).
     */
    private Set<String> givenQuarkusDependencies(Properties settings) {
        List<String> given = new ArrayList<>(request.dependencies);
        given.addAll(Arrays.asList(RuntimeUtil.getDependenciesAsArray(settings)));

        Set<String> answer = new HashSet<>();
        for (String dep : given) {
            MavenGav gav = MavenGav.parseGav(dep);
            if ("io.quarkus".equals(gav.getGroupId()) && gav.getVersion() != null && !gav.getVersion().isBlank()) {
                answer.add(gav.getArtifactId() + ":" + gav.getVersion());
            }
        }
        return answer;
    }

    private List<Map<String, Object>> buildQuarkusDependencyList(
            Set<String> deps, Set<String> givenQuarkusDependencies, MavenGav quarkusCamelBom) {
        List<MavenGav> gavs = new ArrayList<>();

        Path file = request.mavenResolver.downloader().resolveArtifact(quarkusCamelBom).getFile().toPath();
        DocumentBuilderFactory dbf = XmlHelper.createDocumentBuilderFactory();

        try (InputStream in = Files.newInputStream(file)) {
            DocumentBuilder db = dbf.newDocumentBuilder();
            Document dom = db.parse(in);
            XPath xPath = XPathFactory.newDefaultInstance().newXPath();
            for (String dep : deps) {
                MavenGav gav = parseMavenGav(dep);
                String gid = gav.getGroupId();
                String aid = gav.getArtifactId();
                // transform to camel-quarkus extension GAV
                if ("org.apache.camel".equals(gid)) {
                    String qaid = aid.replace("camel-", "camel-quarkus-");
                    if (nodeExists(file, dom, xPath, "org.apache.camel.quarkus", qaid)) {
                        // use quarkus extension
                        gav.setGroupId("org.apache.camel.quarkus");
                        gav.setArtifactId(qaid);
                        gav.setVersion(null); // uses BOM so version should not be included
                    } else if (nodeExists(file, dom, xPath, "org.apache.camel", aid)) {
                        // The Camel artifact is managed in Quarkus Camel BOM
                        gav.setVersion(null);
                    } else {
                        // Use plain camel with hard-coded version
                        gav.setVersion(request.camelVersion);
                    }
                } else if ("io.quarkus".equals(gid) && !"lib".equals(gav.getPackaging())
                        && !givenQuarkusDependencies.contains(aid + ":" + gav.getVersion())) {
                    // a dependency that the run added, which is managed in the Quarkus Platform BOM. The version of the
                    // run can be another one, such as the one of a run with another runtime, whose data is reused. A
                    // version that the user gave is kept, and a local JAR is named by its version
                    gav.setVersion(null);
                }
                gavs.add(gav);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file, e);
        } catch (SAXException e) {
            throw new RuntimeException("Could not parse " + file, e);
        } catch (ParserConfigurationException e) {
            throw new RuntimeException("Could not build a DocumentBuilder", e);
        }

        // replace dependencies with special quarkus dependencies if we can find any
        replaceQuarkusDependencies(gavs);

        ExportHelper.removeDuplicateArtifacts(gavs);

        // sort artifacts
        gavs.sort(ExportHelper.mavenGavComparator());

        List<Map<String, Object>> result = new ArrayList<>();
        for (MavenGav gav : gavs) {
            // Special case, quarkus-pom.ftl already has it included.
            if ("camel-quarkus-core".equals(gav.getArtifactId())) {
                continue;
            }
            Map<String, Object> dep = new HashMap<>();
            dep.put("groupId", gav.getGroupId());
            dep.put("artifactId", gav.getArtifactId());
            if (!"org.apache.camel.kamelets".equals(gav.getGroupId())
                    || !"camel-kamelets".equals(gav.getArtifactId())) {
                // org.apache.camel.kamelets:camel-kamelets is managed in org.apache.camel.quarkus:camel-quarkus-bom
                // as well as in io.quarkus.platform:quarkus-camel-bom
                // so we do not need to add the version for it
                dep.put("version", gav.getVersion());
            }
            dep.put("scope", gav.getScope());
            dep.put("isLib", "lib".equals(gav.getPackaging()));
            dep.put("isKameletsUtils", "camel-kamelets-utils".equals(gav.getArtifactId()));

            result.add(dep);
        }
        return result;
    }

    private boolean nodeExists(Path file, Document dom, XPath xPath, String groupId, String artifactId) {
        final String expr = QuarkusHelper.managedDependencyVersionXPath(groupId, artifactId);
        try {
            return xPath.evaluate(
                    expr,
                    dom,
                    XPathConstants.NODE)
                   != null;
        } catch (XPathExpressionException e) {
            throw new RuntimeException("Could not evaluate XPath expression '" + expr + "' on " + file, e);
        }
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

        if (hasOpenapi(answer) && !hasCamelArtifact(answer, "camel-platform-http")) {
            // include http server if using openapi, as for Camel Main and Spring Boot: the Rest DSL of the OpenAPI spec
            // had no server to serve it on (CAMEL-28915)
            answer.add("mvn:org.apache.camel:camel-platform-http");
        }
        if (request.hawtio) {
            answer.add("mvn:org.apache.camel:camel-management");
            answer.add("mvn:io.hawt:hawtio-quarkus:" + request.hawtioVersion);
        }
        if (settingsFlag(settings, CONSOLE)) {
            // developer console (--console) as the camel-quarkus-console extension
            answer.add("mvn:org.apache.camel:camel-console");
            answer.add("mvn:org.apache.camel:camel-management");
        }

        return answer;
    }

    private static boolean compareGav(MavenGav g1, MavenGav g2) {
        // only check for groupId and artifactId
        return g1.getGroupId().equals(g2.getGroupId()) && g1.getArtifactId().equals(g2.getArtifactId());
    }

}
