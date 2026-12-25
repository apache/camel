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

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.dsl.jbang.run.common.QuarkusPlatform;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.dsl.jbang.run.common.XmlHelper;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.util.CamelCaseOrderedProperties;

import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.CAMEL_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.GAV;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.JAVA_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.KAMELETS_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.LOCAL_KAMELET_DIR;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.RUNTIME;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.SPRING_BOOT_VERSION;

/**
 * The Maven dependencies of an integration, as {@code camel dependency list} shows them: the integration is exported to
 * a temporary Maven project, and the dependencies are read from its {@code pom.xml}, with their versions from the BOMs
 * of the project.
 * <p>
 * The temporary project is the {@code export} directory of the work directory of the request
 * ({@link ExportRequest#workDir}), and it is deleted once the dependencies are read.
 *
 * @since 4.25
 */
public class ProjectDependencies {

    /**
     * The GAV of the temporary project, when the request and application.properties have none.
     */
    public static final String DEFAULT_GAV = "org.example.project:camel-jbang-dummy:1.0";

    private final ExportContext context;

    public ProjectDependencies() {
        this(new ExportContext());
    }

    public ProjectDependencies(ExportContext context) {
        this.context = context;
    }

    /**
     * The dependencies of the integration of the request: {@link #prepare(ExportRequest) prepares} the request, and
     * {@link #resolve(Path, ExportRequest) resolves} the dependencies.
     *
     * @param  request the request, which is completed by the preparation
     * @return         the dependencies, or the exit code of the failure
     */
    public Result resolve(ExportRequest request) throws Exception {
        Path baseDir = prepare(request);
        return resolve(baseDir, request);
    }

    /**
     * Prepares the request: a single directory as the file is the directory of the files of the integration, and the
     * runtime, the GAV and the versions that the application.properties of that directory configure are set on the
     * request, when it has none of its own; an option given on the command line wins (CAMEL-28004). The export
     * directory is the temporary project, and the runtime is Camel Main when none is set. System properties are not
     * read: the caller sets what they configure on the request, after the preparation.
     *
     * @param  request the request, which is completed
     * @return         the base directory of the files of the integration
     */
    public Path prepare(ExportRequest request) {
        Path baseDir = request.baseDir != null ? request.baseDir : Path.of(".");

        PathUtils.removeFilePrefix(request.files);

        // special if user type: camel run . or camel run dirName
        String dir = PathUtils.singleDirectory(request.files);
        if (dir != null) {
            baseDir = Path.of(dir);
            ExportHelper.dirToFiles(dir, request.files);
        }

        // read runtime and gav from properties if not configured
        Path profile = baseDir.resolve("application.properties");
        if (Files.exists(profile)) {
            Properties prop = new CamelCaseOrderedProperties();
            try (InputStream is = Files.newInputStream(profile)) {
                prop.load(is);
            } catch (IOException e) {
                // ignore
            }
            if (request.runtime == null && prop.containsKey(RUNTIME)) {
                request.runtime = RuntimeType.fromValue(prop.getProperty(RUNTIME)).exportRuntime();
            }
            if (request.gav == null) {
                request.gav = prop.getProperty(GAV);
            }
            // allow configuring versions from profile
            request.javaVersion = ProjectExporter.value(request, "java-version", prop, JAVA_VERSION, request.javaVersion);
            request.camelVersion
                    = ProjectExporter.value(request, "camel-version", prop, CAMEL_VERSION, request.camelVersion);
            request.kameletsVersion
                    = ProjectExporter.value(request, "kamelets-version", prop, KAMELETS_VERSION, request.kameletsVersion);
            request.localKameletDir = ProjectExporter.value(request, "local-kamelet-dir", prop, LOCAL_KAMELET_DIR,
                    request.localKameletDir);
            request.quarkusPlatform = QuarkusPlatform.of(prop, request.quarkusPlatform);
            request.springBootVersion = ProjectExporter.value(request, "spring-boot-version", prop, SPRING_BOOT_VERSION,
                    request.springBootVersion);
        }

        // use temporary export dir
        request.exportDir = exportDir(request).toString();
        if (request.runtime == null) {
            request.runtime = RuntimeType.main;
        }
        return baseDir;
    }

    /**
     * Resolves the dependencies of the prepared request: exports it to the temporary project, reads the dependencies of
     * its pom.xml, and deletes the project. The project gets the {@link #DEFAULT_GAV} when the request has no GAV.
     *
     * @param  baseDir the base directory of the files of the integration
     * @param  request the prepared request
     * @return         the dependencies, sorted, or the exit code of the failure
     */
    public Result resolve(Path baseDir, ExportRequest request) throws Exception {
        if (request.gav == null) {
            request.gav = DEFAULT_GAV;
        }
        Path exportDir = exportDir(request);
        try {
            int exit = new ProjectExporter(context).export(baseDir, request);
            if (exit != 0) {
                return new Result(exit, List.of());
            }
            Path pom = exportDir.resolve("pom.xml");
            List<MavenGav> gavs = Files.exists(pom) ? readDependencies(pom, request.kameletsVersion) : new ArrayList<>();
            gavs.sort(ExportHelper.mavenGavComparator());
            return new Result(0, Collections.unmodifiableList(gavs));
        } finally {
            // cleanup dir after complete
            PathUtils.deleteDirectory(exportDir);
        }
    }

    /**
     * Whether a dependency of the project is not listed: jansi (for color logging) and the logging framework.
     */
    public static boolean isSkipped(String groupId, String artifactId) {
        return "org.fusesource.jansi".equals(groupId) || "org.apache.logging.log4j".equals(groupId);
    }

    private static Path exportDir(ExportRequest request) {
        return request.workDir.resolve("export");
    }

    private static List<MavenGav> readDependencies(Path pom, String kameletsVersion) throws Exception {
        DocumentBuilderFactory dbf = XmlHelper.createDocumentBuilderFactory();
        DocumentBuilder db = dbf.newDocumentBuilder();
        Document dom;
        try (InputStream is = Files.newInputStream(pom)) {
            dom = db.parse(is);
        }
        NodeList nl = dom.getElementsByTagName("dependency");
        List<MavenGav> gavs = new ArrayList<>();
        String camelVersion = null;
        String springBootVersion = null;
        String quarkusVersion = null;
        for (int i = 0; i < nl.getLength(); i++) {
            Element node = (Element) nl.item(i);

            // must be child at <project/dependencyManagement> or <project/dependencies>
            String p = node.getParentNode().getNodeName();
            String p2 = node.getParentNode().getParentNode().getNodeName();
            boolean accept = ("dependencyManagement".equals(p2) || "project".equals(p2)) && (p.equals("dependencies"));
            if (!accept) {
                continue;
            }

            String g = node.getElementsByTagName("groupId").item(0).getTextContent();
            String a = node.getElementsByTagName("artifactId").item(0).getTextContent();
            String v = null;
            NodeList vl = node.getElementsByTagName("version");
            if (vl.getLength() > 0) {
                v = vl.item(0).getTextContent();
            }

            // BOMs
            if ("org.apache.camel".equals(g) && "camel-bom".equals(a)) {
                camelVersion = v;
                continue;
            }
            if ("org.apache.camel.springboot".equals(g) && "camel-spring-boot-bom".equals(a)) {
                camelVersion = v;
                continue;
            }
            if ("org.springframework.boot".equals(g) && "spring-boot-dependencies".equals(a)) {
                springBootVersion = v;
                continue;
            }
            if (("${quarkus.platform.group-id}".equals(g) || "io.quarkus.platform".equals(g)) &&
                    ("${quarkus.platform.artifact-id}".equals(a) || "quarkus-bom".equals(a))) {
                if ("${quarkus.platform.version}".equals(v)) {
                    quarkusVersion = dom.getElementsByTagName("quarkus.platform.version").item(0).getTextContent();
                } else {
                    quarkusVersion = v;
                }
                continue;
            }

            // scope
            String scope = null;
            NodeList sl = node.getElementsByTagName("scope");
            if (sl.getLength() > 0) {
                scope = sl.item(0).getTextContent();
            }
            if ("test".equals(scope) || "import".equals(scope)) {
                // skip test/BOM import scopes
                continue;
            }

            // version
            if (v == null && g.equals("org.apache.camel")) {
                v = camelVersion;
            }
            if (v == null && g.equals("org.apache.camel.kamelets")) {
                v = kameletsVersion != null ? kameletsVersion : VersionHelper.extractKameletsVersion();
            }
            if (v == null && g.equals("org.apache.camel.springboot")) {
                v = camelVersion;
            }
            if (v == null && g.equals("org.springframework.boot")) {
                v = springBootVersion;
            }
            if (v == null && (g.equals("io.quarkus") || g.equals("org.apache.camel.quarkus"))) {
                v = quarkusVersion;
            }

            if (isSkipped(g, a)) {
                continue;
            }
            if (v != null) {
                MavenGav gav = MavenGav.parseGav(g + ":" + a + ":" + v);
                gav.setScope(scope);
                gavs.add(gav);
            } else {
                MavenGav gav = MavenGav.parseGav(g + ":" + a);
                gav.setScope(scope);
                gavs.add(gav);
            }
        }
        return gavs;
    }

    /**
     * The dependencies of an integration, or the exit code of the failure to resolve them.
     */
    public static final class Result {

        private final int exitCode;
        private final List<MavenGav> dependencies;

        Result(int exitCode, List<MavenGav> dependencies) {
            this.exitCode = exitCode;
            this.dependencies = dependencies;
        }

        /**
         * 0 when the dependencies are resolved, or the exit code of the failure (as camel dependency list exits with
         * it), which has been printed.
         */
        public int getExitCode() {
            return exitCode;
        }

        /**
         * The dependencies, sorted (Camel first), with their versions (none when the project has none for it); empty
         * when they could not be resolved.
         */
        public List<MavenGav> getDependencies() {
            return dependencies;
        }
    }
}
