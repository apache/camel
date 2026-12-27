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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * Shared holder for Camel dependency reference data used by both {@link DependencyCheckTools} (MCP Tool) and
 * {@link DependencyResources} (MCP Resources).
 * <p>
 * Contains the set of core transitive artifacts and BOM template generation for different runtimes.
 */
@ApplicationScoped
public class DependencyData {

    /**
     * Artifacts that are transitive dependencies of camel-core and do not need to be declared explicitly in a project
     * that declares camel-core. The other core artifacts, such as camel-main and camel-core-engine, do not bring the
     * components in this list.
     */
    private static final Set<String> CAMEL_CORE_TRANSITIVE_ARTIFACTS = Set.of(
            "camel-core", "camel-core-model", "camel-core-engine", "camel-core-processor",
            "camel-core-reifier", "camel-core-languages", "camel-core-catalog",
            "camel-bean", "camel-browse", "camel-cluster", "camel-controlbus",
            "camel-dataformat", "camel-dataset", "camel-direct", "camel-file",
            "camel-health", "camel-language", "camel-log", "camel-mock", "camel-ref",
            "camel-rest", "camel-saga", "camel-scheduler", "camel-seda", "camel-stub",
            "camel-timer", "camel-validator", "camel-xpath", "camel-xslt",
            "camel-xml-io", "camel-xml-jaxb", "camel-xml-jaxp", "camel-yaml-io",
            "camel-api", "camel-base", "camel-base-engine", "camel-management-api",
            "camel-support", "camel-util", "camel-util-json", "camel-tooling-model",
            "camel-xml-io-util", "camel-xml-jaxp-util");

    /**
     * The artifacts that a project declares to get all the core components (camel-direct, camel-timer, ...). Another
     * starter or a Camel Quarkus extension brings the core engine and what its own component needs. An artifact that
     * brings camel-core transitively, such as camel-kamelet-main, is not recognized.
     */
    private static final Set<String> CORE_COMPONENT_PROVIDERS = Set.of("camel-core", "camel-spring-boot-starter");

    private static final List<BomTemplate> BOM_TEMPLATES = List.of(
            new BomTemplate(
                    "main", "org.apache.camel", "camel-bom",
                    "Standard Camel BOM for Camel Main runtime"),
            new BomTemplate(
                    "spring-boot", "org.apache.camel.springboot", "camel-spring-boot-bom",
                    "Camel Spring Boot BOM for Spring Boot runtime"),
            new BomTemplate(
                    "quarkus", "org.apache.camel.quarkus", "camel-quarkus-bom",
                    "Camel Quarkus BOM for Quarkus runtime"));

    /**
     * Get the set of artifacts that are transitive dependencies of camel-core.
     */
    public Set<String> getCoreTransitiveArtifacts() {
        return CAMEL_CORE_TRANSITIVE_ARTIFACTS;
    }

    /**
     * Check if a project gets a core component from camel-core or camel-spring-boot-starter.
     *
     * @param artifactId the artifact
     * @param declared   the artifact ids as written in the pom.xml, not normalized: camel-core-starter is not
     *                   camel-core
     */
    public boolean isProvidedByCore(String artifactId, Collection<String> declared) {
        return CAMEL_CORE_TRANSITIVE_ARTIFACTS.contains(artifactId)
                && declared.stream().anyMatch(CORE_COMPONENT_PROVIDERS::contains);
    }

    /**
     * Get all available BOM templates.
     */
    public List<BomTemplate> getBomTemplates() {
        return BOM_TEMPLATES;
    }

    /**
     * Get the BOM template for a specific runtime.
     *
     * @return the BOM template, or null if the runtime is not recognized
     */
    public BomTemplate getBomTemplate(String runtime) {
        for (BomTemplate template : BOM_TEMPLATES) {
            if (template.runtime().equals(runtime)) {
                return template;
            }
        }
        return null;
    }

    /**
     * Format a BOM dependency management snippet for a given runtime and Camel version.
     */
    public String formatBomSnippet(String runtime, String camelVersion) {
        return formatBomSnippet(runtime, camelVersion, null);
    }

    /**
     * Format a BOM dependency management snippet for a given runtime, without a Camel Quarkus version.
     */
    public String formatBomSnippet(String runtime, String camelVersion, String quarkusPlatformVersion) {
        return formatBomSnippet(runtime, camelVersion, quarkusPlatformVersion, null);
    }

    /**
     * Format a BOM dependency management snippet for a given runtime.
     * <p>
     * The Camel version is the version of the Camel and Camel Spring Boot BOMs only: Camel Quarkus has its own version
     * line, so a Quarkus project imports {@code io.quarkus.platform:quarkus-camel-bom} at the Quarkus platform version
     * when it is known, else the camel-quarkus-bom at the Camel Quarkus version when it is known, else the
     * camel-quarkus-bom with a version to look up.
     *
     * @param camelVersion           the Camel version, or null
     * @param quarkusPlatformVersion the Quarkus platform version, or null
     * @param camelQuarkusVersion    the Camel Quarkus version, or null
     */
    public String formatBomSnippet(
            String runtime, String camelVersion, String quarkusPlatformVersion, String camelQuarkusVersion) {
        BomTemplate template = getBomTemplate(runtime);
        if (template == null) {
            template = BOM_TEMPLATES.get(0); // default to main
        }
        String groupId = template.groupId();
        String artifactId = template.artifactId();
        String ver = camelVersion != null ? camelVersion : "${camel.version}";
        String comment = "";
        if ("quarkus".equals(template.runtime())) {
            if (quarkusPlatformVersion != null) {
                groupId = "io.quarkus.platform";
                artifactId = "quarkus-camel-bom";
                ver = quarkusPlatformVersion;
            } else if (camelQuarkusVersion != null) {
                ver = camelQuarkusVersion;
            } else {
                ver = "${camel-quarkus.version}";
                comment = "            <!-- a Camel Quarkus version, not a Camel version: look it up with "
                          + "camel_version_list runtime=quarkus -->\n";
            }
        }
        return "<dependencyManagement>\n"
               + "    <dependencies>\n"
               + "        <dependency>\n"
               + comment
               + "            <groupId>" + groupId + "</groupId>\n"
               + "            <artifactId>" + artifactId + "</artifactId>\n"
               + "            <version>" + ver + "</version>\n"
               + "            <type>pom</type>\n"
               + "            <scope>import</scope>\n"
               + "        </dependency>\n"
               + "    </dependencies>\n"
               + "</dependencyManagement>";
    }

    /**
     * Holds BOM template information for a Camel runtime.
     */
    public record BomTemplate(
            String runtime,
            String groupId,
            String artifactId,
            String description) {
    }
}
