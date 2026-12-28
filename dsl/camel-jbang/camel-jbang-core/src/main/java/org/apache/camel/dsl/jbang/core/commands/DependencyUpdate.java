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
package org.apache.camel.dsl.jbang.core.commands;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.MavenProjectHelper;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.xml.XmlLineNumberParser;

@CommandDefinition(name = "update", description = "Updates dependencies in Maven pom.xml or Java source files (JBang style)",
                   generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel dependency update" })
public class DependencyUpdate extends DependencyList {

    // aesh allows one @Arguments in a command (aesh #699): the files of DependencyList are the files to update
    public List<Path> targetFiles;

    @Option(name = "clean", hasValue = false,
            description = "Regenerate list of dependencies (do not keep existing dependencies). Not supported for pom.xml")
    protected boolean clean;

    @Option(name = "scan-routes", hasValue = false,
            description = "Sync dependencies from route definitions. Only manages org.apache.camel dependencies,"
                          + " preserving non-Camel dependencies. Removes unused Camel dependencies."
                          + " When only the pom.xml is given, the source files of the Maven project"
                          + " (src/main/java and src/main/resources) are scanned.")
    protected boolean scanRoutes;

    /**
     * The Camel dependencies of a pom.xml that --scan-routes never removes: the core of the runtime, which the routes
     * need without naming it (the resolved dependencies of a runtime have only some of them).
     */
    private static final Set<String> RUNTIME_CORE_ARTIFACTS = Set.of(
            "camel-api", "camel-base", "camel-base-engine", "camel-core", "camel-core-engine", "camel-core-languages",
            "camel-core-model", "camel-core-processor", "camel-core-reifier", "camel-main", "camel-management",
            "camel-management-api", "camel-support", "camel-util",
            "camel-spring-boot", "camel-spring-boot-starter", "camel-spring-boot-engine-starter",
            "camel-quarkus-core");

    private final List<String> deps = new ArrayList<>();
    private final List<MavenGav> gavs = new ArrayList<>();
    // actual target files to update (pom.xml or Java files with //DEPS)
    private final List<Path> updateTargets = new ArrayList<>();

    @Override
    public Integer doCall() throws Exception {
        // clear state from any previous invocation
        deps.clear();
        gavs.clear();
        updateTargets.clear();

        targetFiles = files.stream().map(Path::of).toList();
        files.clear();
        if (targetFiles.isEmpty()) {
            printer().printErr("Missing the pom.xml or Java source files to update");
            return CliExitCode.USAGE;
        }

        if (clean && scanRoutes) {
            printer().printErr("Options --clean and --scan-routes are mutually exclusive");
            return CliExitCode.USAGE;
        }

        // every file is a source file of the export pipeline: the Java files for their //DEPS and the route
        // definition files (YAML, XML) for the dependency resolution (a pom.xml is skipped there).
        // The command line can also give them to the files of the export, so they are set only from here.
        this.files.clear();
        for (Path file : targetFiles) {
            if (!Files.exists(file)) {
                printer().printErr("Source file does not exist: " + file);
                return CliExitCode.FILE_NOT_FOUND;
            }
            String name = file.getFileName().toString();
            String ext = FileUtil.onlyExt(name, true);
            if ("pom.xml".equals(name) || "java".equals(ext)) {
                updateTargets.add(file);
            }
            this.files.add(file.toString());
        }

        if (scanRoutes && updateTargets.size() == 1 && targetFiles.size() == 1
                && "pom.xml".equals(updateTargets.get(0).getFileName().toString())) {
            // only the pom.xml is given: the routes are the source files of the Maven project. Without them, the
            // export runs the pom.xml as camel run pom.xml does, which adds every dependency of the pom.xml to the
            // dependencies of the routes, so --scan-routes never found an unused one (CAMEL-28916)
            Integer exit = scanMavenProject(updateTargets.get(0));
            if (exit != null) {
                return exit;
            }
        }

        if (scanRoutes) {
            // in scan-routes mode, strip existing //DEPS from Java target files before the export pipeline
            // runs, so only actual route-based dependencies are resolved (not stale //DEPS)
            for (Path file : updateTargets) {
                String ext = FileUtil.onlyExt(file.getFileName().toString(), true);
                if ("java".equals(ext)) {
                    stripJBangDeps(file);
                }
            }
        }

        if (updateTargets.isEmpty()) {
            printer().printErr("No target files (pom.xml or Java source files) specified");
            return CliExitCode.USAGE;
        }

        // validate that all update targets are of the same type (all Maven or all JBang)
        boolean hasMaven = updateTargets.stream().anyMatch(f -> "pom.xml".equals(f.getFileName().toString()));
        boolean hasJava = updateTargets.stream().anyMatch(f -> !"pom.xml".equals(f.getFileName().toString()));
        if (hasMaven && hasJava) {
            printer().printErr("Cannot mix pom.xml and Java source files as update targets");
            return CliExitCode.USAGE;
        }

        Path firstTarget = updateTargets.get(0);
        boolean maven = hasMaven;

        if (clean && !maven) {
            // in clean mode: remove all DEPS first
            for (Path file : updateTargets) {
                updateJBangSource(file);
            }
        }

        if (maven && exportOptions.runtime == null) {
            // Basic heuristic to determine if the project is a Quarkus or Spring Boot one.
            String pomContent = new String(Files.readAllBytes(firstTarget));
            if (pomContent.contains("quarkus")) {
                exportOptions.runtime = RuntimeType.quarkus;
            } else if (pomContent.contains("spring-boot")) {
                exportOptions.runtime = RuntimeType.springBoot;
            } else if (pomContent.contains("camel-main")) {
                exportOptions.runtime = RuntimeType.main;
            } else {
                // In case no specific word found, we keep the runtime type unset even if the fallback is currently on Main Runtime type
            }
        }

        return super.doCall();
    }

    /**
     * Gives the source files of the Maven project of the pom.xml (src/main/java and src/main/resources) to the export,
     * in place of the pom.xml, as camel run pom.xml finds them. The non-Camel dependencies of the pom.xml are given
     * too, so the Java sources compile in the run that finds the dependencies of the routes; the Camel ones are left
     * out, as they are what the scan finds.
     *
     * @return the exit code when the project has no source files, else null
     */
    private Integer scanMavenProject(Path pom) throws Exception {
        Path projectDir = pom.toAbsolutePath().getParent();
        List<String> sources = MavenProjectHelper.scanMavenProject(projectDir);
        if (sources.isEmpty()) {
            printer().printErr("No source files in src/main/java or src/main/resources of the Maven project: " + projectDir
                               + ". Give the route files to scan with the pom.xml");
            return CliExitCode.FILE_NOT_FOUND;
        }
        this.files.clear();
        this.files.addAll(sources);
        for (String dep : MavenProjectHelper.scanMavenDependenciesFromPom(pom.toAbsolutePath())) {
            if (!dep.startsWith("mvn:org.apache.camel")) {
                exportOptions.dependencies.add(dep);
            }
        }
        return null;
    }

    @Override
    protected void outputGav(MavenGav gav, int index, int total) {
        try {
            Path firstTarget = updateTargets.get(0);
            boolean maven = "pom.xml".equals(firstTarget.getFileName().toString());
            if (maven) {
                outputGavMaven(gav, index, total);
            } else {
                outputGavJBang(gav, index, total);
            }
        } catch (Exception e) {
            printer().printErr("Cannot update dependencies due to " + e.getMessage(), e);
        }
    }

    protected void outputGavMaven(MavenGav gav, int index, int total) throws Exception {
        gavs.add(gav);

        boolean last = total - index <= 1;
        if (last) {
            for (Path file : updateTargets) {
                updateMavenSource(file);
            }
        }
    }

    protected void outputGavJBang(MavenGav gav, int index, int total) {
        if (index == 0) {
            deps.add("//DEPS org.apache.camel:camel-bom:" + gav.getVersion() + "@pom");
        }
        if (gav.getGroupId().equals("org.apache.camel")) {
            // jbang has version in @pom so we should remove this
            gav.setVersion(null);
        }
        String line = "//DEPS " + gav;
        if (!deps.contains(line)) {
            deps.add(line);
        }
        boolean last = total - index <= 1;
        if (last) {
            for (Path file : updateTargets) {
                if (scanRoutes) {
                    syncJBangSource(file);
                } else {
                    updateJBangSource(file);
                }
            }
        }
    }

    /**
     * Writes the lines with the line separator of the file, and a newline at the end when the file had one: it dropped
     * the last newline, and wrote CRLF on Windows into a file of LF lines (CAMEL-26931).
     */
    static void writeLikeTheFile(Path file, List<String> lines) throws IOException {
        String original = Files.exists(file) ? Files.readString(file) : "";
        String separator = original.contains("\r\n") ? "\r\n" : "\n";
        String text = String.join(separator, lines);
        if (original.isEmpty() || original.endsWith("\n")) {
            text += separator;
        }
        Files.writeString(file, text);
    }

    private void updateJBangSource(Path file) {
        try {
            List<String> lines = Files.readAllLines(file);
            List<String> answer = new ArrayList<>();

            // find position of where the old DEPS was
            int pos = -1;
            for (int i = 0; i < lines.size(); i++) {
                String o = lines.get(i);
                // remove leading comments
                String l = o.trim();
                while (l.startsWith("#")) {
                    l = l.substring(1);
                }
                if (l.startsWith("//DEPS ")) {
                    if (pos == -1) {
                        pos = i;
                    }
                } else {
                    answer.add(o);
                }
            }
            // add after shebang in top
            if (pos == -1) {
                if (!answer.isEmpty() && answer.get(0).trim().startsWith("///usr/bin/env jbang")) {
                    pos = 1;
                }
            }
            if (pos == -1) {
                pos = 0;
            }

            // reverse collection as we insert pos based
            List<String> depsToInsert = new ArrayList<>(deps);
            Collections.reverse(depsToInsert);
            for (String dep : depsToInsert) {
                answer.add(pos, dep);
            }

            writeLikeTheFile(file, answer);
        } catch (Exception e) {
            printer().printErr("Error updating source file: " + file + " due to: " + e.getMessage());
        }
    }

    /**
     * Syncs JBang source file dependencies: preserves non-Camel //DEPS, replaces Camel //DEPS with the resolved set.
     */
    private void syncJBangSource(Path file) {
        try {
            List<String> lines = Files.readAllLines(file);
            List<String> answer = new ArrayList<>();

            // collect non-Camel DEPS and find insertion position
            List<String> nonCamelDeps = new ArrayList<>();
            int pos = -1;
            for (int i = 0; i < lines.size(); i++) {
                String o = lines.get(i);
                // remove leading comment chars to inspect
                String l = o.trim();
                while (l.startsWith("#")) {
                    l = l.substring(1);
                }
                if (l.startsWith("//DEPS ")) {
                    if (pos == -1) {
                        pos = i;
                    }
                    // check if this is a Camel dependency
                    String depPart = l.substring("//DEPS ".length()).trim();
                    if (!isCamelDependency(depPart)) {
                        nonCamelDeps.add(o);
                    }
                } else {
                    answer.add(o);
                }
            }
            // add after shebang in top
            if (pos == -1) {
                if (!answer.isEmpty() && answer.get(0).trim().startsWith("///usr/bin/env jbang")) {
                    pos = 1;
                }
            }
            if (pos == -1) {
                pos = 0;
            }

            // build combined deps: Camel deps (from resolved) + non-Camel deps (preserved)
            Set<String> seen = new LinkedHashSet<>();
            List<String> allDeps = new ArrayList<>();

            // add resolved Camel deps first
            for (String dep : deps) {
                if (seen.add(dep)) {
                    allDeps.add(dep);
                }
            }
            // add preserved non-Camel deps
            for (String dep : nonCamelDeps) {
                if (seen.add(dep)) {
                    allDeps.add(dep);
                }
            }

            // reverse collection as we insert pos based
            Collections.reverse(allDeps);
            for (String dep : allDeps) {
                answer.add(pos, dep);
            }

            writeLikeTheFile(file, answer);
        } catch (Exception e) {
            printer().printErr("Error updating source file: " + file + " due to: " + e.getMessage());
        }
    }

    /**
     * Strips Camel //DEPS lines from a JBang-style source file (in-place), preserving non-Camel //DEPS. This is used in
     * scan-routes mode to prevent stale Camel //DEPS from being picked up by the export pipeline.
     */
    private void stripJBangDeps(Path file) {
        try {
            List<String> lines = Files.readAllLines(file);
            List<String> answer = new ArrayList<>();
            for (String line : lines) {
                String l = line.trim();
                while (l.startsWith("#")) {
                    l = l.substring(1);
                }
                if (l.startsWith("//DEPS ")) {
                    String depPart = l.substring("//DEPS ".length()).trim();
                    if (isCamelDependency(depPart)) {
                        // skip Camel deps — they will be re-added from route resolution
                        continue;
                    }
                }
                answer.add(line);
            }
            writeLikeTheFile(file, answer);
        } catch (Exception e) {
            printer().printErr("Error stripping //DEPS from: " + file + " due to: " + e.getMessage());
        }
    }

    /**
     * Check if a JBang dependency GAV string is a Camel dependency. Uses exact prefix "org.apache.camel:" (with colon)
     * because JBang files only use the org.apache.camel group (not springboot/quarkus variants). For Maven pom.xml, see
     * syncMavenSource which uses startsWith("org.apache.camel") without colon to also match org.apache.camel.springboot
     * and org.apache.camel.quarkus groups.
     */
    private static boolean isCamelDependency(String dep) {
        // handle @pom suffix
        String d = dep;
        if (d.endsWith("@pom")) {
            d = d.substring(0, d.length() - 4);
        }
        return d.startsWith("org.apache.camel:");
    }

    private void updateMavenSource(Path file) throws Exception {
        // the compile scope dependencies of <project/dependencies>, which --scan-routes may remove
        List<MavenGav> existingGavs = new ArrayList<>();
        // the groupId:artifactId of all the dependencies of <project/dependencies>, whatever their scope, which are not
        // added again (a pom.xml may name an artifact only once)
        Set<String> declaredGAs = new LinkedHashSet<>();

        if (Files.exists(file)) {
            // use line number parser as we want to find where to add new Camel JARs after the existing Camel JARs
            Document dom = XmlLineNumberParser.parseXml(Files.newInputStream(file));
            String camelVersion = null;
            NodeList nl = dom.getElementsByTagName("dependency");
            for (int i = 0; i < nl.getLength(); i++) {
                Element node = (Element) nl.item(i);

                // must be child at <project/dependencyManagement> or <project/dependencies>
                String p = node.getParentNode().getNodeName();
                String p2 = node.getParentNode().getParentNode().getNodeName();
                boolean accept = ("dependencyManagement".equals(p2) || "project".equals(p2)) && (p.equals("dependencies"));
                if (!accept) {
                    continue;
                }
                // a dependency of <project/dependencyManagement> is not a dependency of the project: it only gives
                // the Camel version, and is neither removed nor the place where new dependencies are added
                boolean managed = "dependencyManagement".equals(p2);

                String g = node.getElementsByTagName("groupId").item(0).getTextContent();
                String a = node.getElementsByTagName("artifactId").item(0).getTextContent();
                String v = null;
                NodeList vl = node.getElementsByTagName("version");
                if (vl.getLength() > 0) {
                    v = vl.item(0).getTextContent();
                }
                String scope = null;
                vl = node.getElementsByTagName("scope");
                if (vl.getLength() > 0) {
                    scope = vl.item(0).getTextContent();
                }
                if (!managed) {
                    declaredGAs.add(g + ":" + a);
                }
                if (scope != null && !"compile".equals(scope)) {
                    // a test, provided, runtime or import scope dependency is kept as it is
                    continue;
                }

                if ("org.apache.camel".equals(g) || "org.apache.camel.springboot".equals(g)) {
                    camelVersion = v;
                }
                if (managed) {
                    continue;
                }
                if (v != null) {
                    existingGavs.add(MavenGav.parseGav(g + ":" + a + ":" + v));
                } else {
                    existingGavs.add(MavenGav.parseGav(g + ":" + a));
                }
            }

            // find out which JARs are new
            List<MavenGav> updates = new ArrayList<>();
            for (MavenGav gav : gavs) {
                MavenGav target;
                if ("org.apache.camel.kamelets".equals(gav.getGroupId())) {
                    // special for kamelets (should be as-is)
                    target = gav;
                } else if (camelVersion != null) {
                    target = MavenGav.parseGav(gav.getGroupId() + ":" + gav.getArtifactId() + ":" + camelVersion);
                } else {
                    target = MavenGav.parseGav(gav.getGroupId() + ":" + gav.getArtifactId());
                }
                updates.add(target);
            }
            // sort the new JARs being added
            updates.sort(ExportHelper.mavenGavComparator());

            if (scanRoutes) {
                // in scan-routes mode, sync Camel deps: add missing, remove unused
                syncMavenSource(file, dom, existingGavs, declaredGAs, updates);
            } else {
                // default mode: only add new deps
                addMavenDeps(file, existingGavs, declaredGAs, updates, findInsertLine(dom));
            }
        } else {
            outPrinter().println("pom.xml not found " + file.toAbsolutePath());
        }
    }

    private void addMavenDeps(
            Path file, List<MavenGav> existingGavs, Set<String> declaredGAs, List<MavenGav> updates, int targetLineNumber)
            throws Exception {
        List<MavenGav> toBeUpdated = new ArrayList<>();
        for (MavenGav update : updates) {
            if (!existingGavs.contains(update)
                    && !declaredGAs.contains(update.getGroupId() + ":" + update.getArtifactId())) {
                toBeUpdated.add(update);
            }
        }

        if (!toBeUpdated.isEmpty() && targetLineNumber > 0) {
            String content = IOHelper.loadText(Files.newInputStream(file));
            String[] lines = content.split("\n");
            content = insertMavenDeps(lines, toBeUpdated, targetLineNumber);
            Files.writeString(file, content);
            int changes = toBeUpdated.size();
            if (changes > 1) {
                outPrinter().println("Updating pom.xml with " + changes + " dependencies added");
            } else {
                outPrinter().println("Updating pom.xml with 1 dependency added");
            }
        } else {
            outPrinter().println("No updates to pom.xml");
        }
    }

    private void syncMavenSource(
            Path file, Document dom, List<MavenGav> existingGavs, Set<String> declaredGAs, List<MavenGav> resolvedGavs)
            throws Exception {

        // determine which existing Camel deps are no longer needed
        Set<String> resolvedGAs = new LinkedHashSet<>();
        for (MavenGav gav : resolvedGavs) {
            resolvedGAs.add(gav.getGroupId() + ":" + gav.getArtifactId());
        }

        // find Camel deps to remove (exist in pom but not in resolved set): only compile scope dependencies of
        // <project/dependencies> are candidates (test scope ones such as camel-test-junit6 are never removed)
        List<String> toRemove = new ArrayList<>();
        for (MavenGav gav : existingGavs) {
            String ga = gav.getGroupId() + ":" + gav.getArtifactId();
            boolean isCamel = gav.getGroupId().startsWith("org.apache.camel");
            if (isCamel && !resolvedGAs.contains(ga) && !isKeptCamelDependency(gav.getArtifactId())) {
                toRemove.add(ga);
            }
        }

        // find Camel deps to add (in resolved but not in pom, in any scope)
        List<MavenGav> toAdd = new ArrayList<>();
        for (MavenGav gav : resolvedGavs) {
            String ga = gav.getGroupId() + ":" + gav.getArtifactId();
            if (!declaredGAs.contains(ga)) {
                toAdd.add(gav);
            }
        }

        int added = toAdd.size();
        int removed = toRemove.size();

        if (added == 0 && removed == 0) {
            outPrinter().println("No updates to pom.xml");
            return;
        }

        // process file: remove unused Camel deps and add new ones
        String content = IOHelper.loadText(Files.newInputStream(file));
        String[] lines = content.split("\n");

        if (removed > 0) {
            content = removeMavenDeps(lines, dom, toRemove);
        }

        if (added > 0) {
            // re-parse to get updated line numbers after removals
            Document target = dom;
            if (removed > 0) {
                lines = content.split("\n");
                target = XmlLineNumberParser.parseXml(
                        new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
            }
            int insertLine = findInsertLine(target);
            if (insertLine > 0) {
                content = insertMavenDeps(lines, toAdd, insertLine);
            } else {
                // no Camel dependency to add them after
                added = 0;
            }
        }

        if (added == 0 && removed == 0) {
            outPrinter().println("No updates to pom.xml");
            return;
        }

        Files.writeString(file, content);

        StringBuilder msg = new StringBuilder("Updating pom.xml with ");
        if (added > 0) {
            msg.append(added).append(added == 1 ? " dependency added" : " dependencies added");
        }
        if (removed > 0) {
            if (added > 0) {
                msg.append(" and ");
            }
            msg.append(removed).append(removed == 1 ? " dependency removed" : " dependencies removed");
        }
        outPrinter().println(msg.toString());
    }

    /**
     * Whether a Camel dependency of the pom.xml is kept by --scan-routes although the routes do not name it: a BOM, or
     * the core of the runtime.
     */
    private static boolean isKeptCamelDependency(String artifactId) {
        return artifactId.endsWith("-bom") || RUNTIME_CORE_ARTIFACTS.contains(artifactId);
    }

    /**
     * The line where new Camel dependencies are added: the end line of the last Camel dependency of
     * {@code <project/dependencies>} that is not of another scope than compile (such as camel-test-junit6 in test
     * scope), else of the last Camel dependency of any scope, else -1.
     */
    private static int findInsertLine(Document dom) {
        int lastCompile = -1;
        int lastAny = -1;
        NodeList nl = dom.getElementsByTagName("dependency");
        for (int i = 0; i < nl.getLength(); i++) {
            Element node = (Element) nl.item(i);
            String p = node.getParentNode().getNodeName();
            String p2 = node.getParentNode().getParentNode().getNodeName();
            if (!"project".equals(p2) || !"dependencies".equals(p)) {
                continue;
            }
            String g = node.getElementsByTagName("groupId").item(0).getTextContent();
            if (!g.startsWith("org.apache.camel")) {
                continue;
            }
            String num = (String) node.getUserData(XmlLineNumberParser.LINE_NUMBER_END);
            if (num == null) {
                continue;
            }
            int line = Integer.parseInt(num);
            lastAny = line;
            NodeList sl = node.getElementsByTagName("scope");
            String scope = sl.getLength() > 0 ? sl.item(0).getTextContent().trim() : null;
            if (scope == null || "compile".equals(scope)) {
                lastCompile = line;
            }
        }
        return lastCompile > 0 ? lastCompile : lastAny;
    }

    private String removeMavenDeps(String[] lines, Document dom, List<String> toRemove) {
        // find line ranges of dependencies to remove
        List<int[]> rangesToRemove = new ArrayList<>();
        NodeList nl = dom.getElementsByTagName("dependency");
        for (int i = 0; i < nl.getLength(); i++) {
            Element node = (Element) nl.item(i);
            String p = node.getParentNode().getNodeName();
            String p2 = node.getParentNode().getParentNode().getNodeName();
            // only the compile scope dependencies of <project/dependencies>, as in updateMavenSource
            if (!"project".equals(p2) || !"dependencies".equals(p)) {
                continue;
            }
            NodeList sl = node.getElementsByTagName("scope");
            String scope = sl.getLength() > 0 ? sl.item(0).getTextContent() : null;
            if (scope != null && !"compile".equals(scope)) {
                continue;
            }
            String g = node.getElementsByTagName("groupId").item(0).getTextContent();
            String a = node.getElementsByTagName("artifactId").item(0).getTextContent();
            String ga = g + ":" + a;
            if (toRemove.contains(ga)) {
                String startNum = (String) node.getUserData(XmlLineNumberParser.LINE_NUMBER);
                String endNum = (String) node.getUserData(XmlLineNumberParser.LINE_NUMBER_END);
                if (startNum != null && endNum != null) {
                    rangesToRemove.add(new int[] { Integer.parseInt(startNum), Integer.parseInt(endNum) });
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        boolean previousSkipped = false;
        for (int i = 0; i < lines.length; i++) {
            int lineNum = i + 1; // 1-based
            boolean skip = false;
            for (int[] range : rangesToRemove) {
                if (lineNum >= range[0] && lineNum <= range[1]) {
                    skip = true;
                    break;
                }
            }
            if (!skip) {
                // skip blank line immediately following a removed block to avoid double-blank-lines
                if (previousSkipped && lines[i].trim().isEmpty()) {
                    previousSkipped = false;
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append("\n");
                }
                sb.append(lines[i]);
            }
            previousSkipped = skip;
        }
        return sb.toString();
    }

    private String insertMavenDeps(String[] lines, List<MavenGav> toAdd, int targetLineNumber) {
        // respect indent from existing lines
        String line = lines[targetLineNumber - 1];
        String beforeTag = StringHelper.before(line, "<");
        int indent = beforeTag != null ? StringHelper.countChar(beforeTag, ' ') : 8;
        String pad = " ".repeat(indent);
        String line2 = targetLineNumber >= 2 ? lines[targetLineNumber - 2] : line;
        String beforeTag2 = StringHelper.before(line2, "<");
        int indent2 = beforeTag2 != null ? StringHelper.countChar(beforeTag2, ' ') : indent + 4;
        String pad2 = " ".repeat(indent2);

        StringJoiner sj = new StringJoiner("");
        for (MavenGav gav : toAdd) {
            sj.add("\n").add(pad).add("<dependency>\n");
            sj.add(pad2).add("<groupId>" + gav.getGroupId() + "</groupId>\n");
            sj.add(pad2).add("<artifactId>" + gav.getArtifactId() + "</artifactId>\n");
            if (gav.getVersion() != null) {
                sj.add(pad2).add("<version>" + gav.getVersion() + "</version>\n");
            }
            if (gav.getScope() != null) {
                sj.add(pad2).add("<scope>" + gav.getScope() + "</scope>\n");
            }
            sj.add(pad).add("</dependency>");
        }

        StringJoiner out = new StringJoiner("\n");
        for (int i = 0; i < lines.length; i++) {
            out.add(lines[i]);
            if (i == targetLineNumber - 1) {
                out.add(sj.toString());
            }
        }
        return out.toString();
    }

}
