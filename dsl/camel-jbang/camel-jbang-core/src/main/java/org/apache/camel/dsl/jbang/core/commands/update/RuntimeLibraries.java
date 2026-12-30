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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.camel.dsl.jbang.core.commands.ai.ProjectArtifacts;
import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeCves;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeLibraries;
import org.apache.camel.dsl.jbang.run.common.QuarkusHelper.QuarkusPlatformBom;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.maven.MavenResolutionException;
import org.apache.camel.tooling.model.ReleaseModel;

/**
 * The third-party libraries that the Camel components of a project bring in a Camel release, on the runtime of the
 * project. Spring Boot and Quarkus give many libraries a version of their own: the Spring Boot version is the one that
 * the Camel release is built with, and the Quarkus platform the one that has the Camel release. For the version in use,
 * it is the one of the project when its pom.xml tells it.
 */
final class RuntimeLibraries implements UpgradeLibraries.Resolver {

    private static final String SPRING_BOOT = "org.springframework.boot";
    private static final String SPRING_BOOT_BOM = SPRING_BOOT + ":spring-boot-dependencies";

    private final String runtime;
    private final String inUse;
    private final Set<String> dependencies;
    private final Map<String, String> boms;
    private final ProjectUpgradeCheck.Sources sources;
    // the Quarkus platforms by Camel version
    private final Map<String, QuarkusPlatformBom> platforms = new TreeMap<>();

    /**
     * @param runtime      main, spring-boot or quarkus
     * @param inUse        the Camel version in use
     * @param dependencies the Camel dependencies of the project, as {@code groupId:artifactId}
     * @param boms         the BOMs and parents of the project with their version, by {@code groupId:artifactId}
     * @param sources      where the libraries come from
     */
    RuntimeLibraries(String runtime, String inUse, Set<String> dependencies, Map<String, String> boms,
                     ProjectUpgradeCheck.Sources sources) {
        this.runtime = runtime;
        this.inUse = inUse;
        this.dependencies = dependencies;
        this.boms = boms;
        this.sources = sources;
    }

    /** Whether the BOM or parent is the one of the runtime, which is known, unlike the others of the project. */
    static boolean isOfRuntime(String bom) {
        return bom.startsWith(SPRING_BOOT + ":") || bom.endsWith(":quarkus-bom") || bom.endsWith(":quarkus-camel-bom");
    }

    @Override
    public String runtimeName() {
        return switch (runtime) {
            case "spring-boot" -> "Spring Boot";
            case "quarkus" -> "Quarkus";
            default -> null;
        };
    }

    @Override
    public String runtimeVersion(String version) throws Exception {
        return switch (runtime) {
            case "spring-boot" -> springBoot(version);
            case "quarkus" -> platform(version).version();
            default -> null;
        };
    }

    /** The releases to compare. Quarkus only has a platform for some of the Camel releases. */
    @Override
    public List<String> releases(String from, String to, List<ReleaseModel> known) throws Exception {
        List<String> all = UpgradeCves.releases(from, to, known);
        if (!"quarkus".equals(runtime)) {
            return all;
        }
        Set<String> answer = new TreeSet<>(Versions::compare);
        for (String version : List.of(from, to)) {
            platform(version);
            answer.add(version);
        }
        Set<String> lines = new LinkedHashSet<>();
        for (String version : all) {
            // the newest platform of each line
            if (lines.add(Versions.lineOf(version))) {
                QuarkusPlatformBom platform = sources.platforms().apply(version);
                String camel = platform != null ? platform.camelVersion() : null;
                if (camel != null && Versions.compare(camel, from) > 0 && Versions.compare(camel, to) < 0
                        && lines.contains(Versions.lineOf(camel))) {
                    platforms.putIfAbsent(camel, platform);
                    answer.add(camel);
                }
            }
        }
        return List.copyOf(answer);
    }

    @Override
    public List<MavenGav> collect(String version, Set<String> artifacts) throws Exception {
        List<String> gavs = new ArrayList<>();
        List<String> managed = new ArrayList<>();
        switch (runtime) {
            case "spring-boot" -> {
                managed.add(SPRING_BOOT_BOM + ":pom:" + springBoot(version));
                gavs.add("org.apache.camel.springboot:camel-spring-boot-starter:" + version);
                // the starters of the project, and the components that only its routes tell about
                Set<String> own = new TreeSet<>();
                for (String dependency : dependencies) {
                    if (dependency.startsWith("org.apache.camel.springboot:")) {
                        own.add(ProjectArtifacts.artifactOf(dependency));
                        gavs.add(dependency + ":" + version);
                    }
                }
                artifacts.stream().filter(a -> !own.contains(a))
                        .forEach(a -> gavs.add("org.apache.camel:" + a + ":" + version));
            }
            case "quarkus" -> {
                QuarkusPlatformBom platform = platform(version);
                managed.add(platform.groupId() + ":quarkus-bom:pom:" + platform.version());
                managed.add(platform.groupId() + ":quarkus-camel-bom:pom:" + platform.version());
                // the platform has the versions of the extensions
                gavs.add("org.apache.camel.quarkus:camel-quarkus-core");
                artifacts.forEach(a -> gavs.add("org.apache.camel.quarkus:" + a.replaceFirst("^camel-", "camel-quarkus-")));
            }
            default -> {
                gavs.add("org.apache.camel:camel-core:" + version);
                artifacts.forEach(a -> gavs.add("org.apache.camel:" + a + ":" + version));
            }
        }
        // what the tests use is not part of the application
        List<String> used = gavs.stream().filter(g -> !g.contains(":camel-test")).distinct().toList();
        return sources.downloader().collectArtifacts(used, managed, Set.of(), version.contains("SNAPSHOT"));
    }

    /** The Spring Boot version of the project, or the one that the Camel release is built with. */
    private String springBoot(String version) throws UpgradeLibraries.NotAvailableException {
        if (version.equals(inUse)) {
            for (String artifact : List.of(SPRING_BOOT + ":spring-boot-starter-parent", SPRING_BOOT_BOM)) {
                // empty when the pom.xml does not tell it
                if (!boms.getOrDefault(artifact, "").isEmpty()) {
                    return boms.get(artifact);
                }
            }
        }
        String answer = null;
        try {
            answer = sources.downloader().resolveArtifactDescriptor("org.apache.camel.springboot:spring-boot:pom:" + version,
                    Set.of()).properties().get("spring-boot-version");
        } catch (MavenResolutionException e) {
            // told below, without the repository URLs of the exception, which can have credentials
        }
        if (answer == null) {
            throw new UpgradeLibraries.NotAvailableException(
                    "The Spring Boot version of Camel " + version + " could not be read from the Maven repositories");
        }
        return answer;
    }

    /** The Quarkus platform of the project, or the one that has the Camel release. */
    private QuarkusPlatformBom platform(String version) throws UpgradeLibraries.NotAvailableException {
        QuarkusPlatformBom answer = platforms.get(version);
        if (answer == null && version.equals(inUse)) {
            for (Map.Entry<String, String> bom : boms.entrySet()) {
                if (!bom.getValue().isEmpty()
                        && (bom.getKey().endsWith(":quarkus-camel-bom") || bom.getKey().endsWith(":quarkus-bom"))) {
                    String groupId = bom.getKey().substring(0, bom.getKey().indexOf(':'));
                    answer = new QuarkusPlatformBom(groupId, bom.getValue(), version, null);
                }
            }
        }
        if (answer == null) {
            answer = sources.platforms().apply(version);
            if (answer == null || !version.equals(answer.camelVersion())) {
                String other = answer != null ? answer.camelVersion() : null;
                throw new UpgradeLibraries.NotAvailableException(
                        "No Quarkus platform with Camel " + version + " was found"
                                                                 + (other != null
                                                                         && Versions.lineOf(version)
                                                                                 .equals(Versions.lineOf(other))
                                                                                         ? ": the newest one of this line, "
                                                                                           + answer.version() + ", has Camel "
                                                                                           + other
                                                                                         : ""));
            }
        }
        platforms.put(version, answer);
        return answer;
    }
}
