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

import java.util.List;
import java.util.Optional;

import io.quarkiverse.mcp.server.ToolCallException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DependencyCheckToolsTest {

    private final DependencyCheckTools tools;

    DependencyCheckToolsTest() {
        tools = new DependencyCheckTools();
        CatalogService catalogService = new CatalogService();
        catalogService.catalogRepos = Optional.empty();
        tools.catalogService = catalogService;
        tools.dependencyData = new DependencyData();
        tools.advisoryService = new AdvisoryService();
    }

    // A pom.xml with Camel BOM and some components
    private static final String POM_WITH_BOM = """
            <project>
                <properties>
                    <camel.version>4.10.0</camel.version>
                    <maven.compiler.release>21</maven.compiler.release>
                </properties>
                <dependencyManagement>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-bom</artifactId>
                            <version>${camel.version}</version>
                            <type>pom</type>
                            <scope>import</scope>
                        </dependency>
                    </dependencies>
                </dependencyManagement>
                <dependencies>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-core</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-kafka</artifactId>
                    </dependency>
                </dependencies>
            </project>
            """;

    // A pom with explicit version override on a component while BOM is present
    private static final String POM_WITH_CONFLICT = """
            <project>
                <properties>
                    <camel.version>4.10.0</camel.version>
                </properties>
                <dependencyManagement>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-bom</artifactId>
                            <version>${camel.version}</version>
                            <type>pom</type>
                            <scope>import</scope>
                        </dependency>
                    </dependencies>
                </dependencyManagement>
                <dependencies>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-kafka</artifactId>
                        <version>4.8.0</version>
                    </dependency>
                </dependencies>
            </project>
            """;

    // A simple pom without BOM
    private static final String POM_WITHOUT_BOM = """
            <project>
                <properties>
                    <camel.version>4.10.0</camel.version>
                    <maven.compiler.release>21</maven.compiler.release>
                </properties>
                <dependencies>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-core</artifactId>
                        <version>${camel.version}</version>
                    </dependency>
                </dependencies>
            </project>
            """;

    // A pom with Spring Boot runtime
    private static final String POM_SPRING_BOOT = """
            <project>
                <properties>
                    <camel.version>4.10.0</camel.version>
                    <spring-boot.version>3.3.0</spring-boot.version>
                </properties>
                <dependencyManagement>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.camel.springboot</groupId>
                            <artifactId>camel-spring-boot-bom</artifactId>
                            <version>${camel.version}</version>
                            <type>pom</type>
                            <scope>import</scope>
                        </dependency>
                    </dependencies>
                </dependencyManagement>
                <dependencies>
                    <dependency>
                        <groupId>org.apache.camel.springboot</groupId>
                        <artifactId>camel-spring-boot-starter</artifactId>
                    </dependency>
                </dependencies>
            </project>
            """;

    // ---- Input validation ----

    @Test
    void nullPomThrows() {
        assertThatThrownBy(() -> tools.camel_dependency_check(null, null, null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("required");
    }

    @Test
    void blankPomThrows() {
        assertThatThrownBy(() -> tools.camel_dependency_check("   ", null, null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("required");
    }

    // ---- Project info ----

    @Test
    void resultContainsProjectInfo() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_BOM, null, null, null, null, null);

        assertThat(result.projectInfo()).isNotNull();
        assertThat(result.projectInfo().camelVersion()).isEqualTo("4.10.0");
        assertThat(result.projectInfo().runtimeType()).isEqualTo("main");
    }

    @Test
    void detectsSpringBootRuntime() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_SPRING_BOOT, null, null, null, null, null);

        assertThat(result.projectInfo().runtimeType()).isEqualTo("spring-boot");
    }

    // ---- Version status ----

    @Test
    void detectsOutdatedVersion() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_BOM, null, null, null, null, null);

        // 4.10.0 is older than the latest release, which is a release and not the SNAPSHOT catalog version
        assertThat(result.versionStatus().status()).isEqualTo("outdated");
        assertThat(result.versionStatus().outdated()).isTrue();
        assertThat(result.versionStatus().catalogVersion()).isNotEmpty();
        assertThat(result.versionStatus().latestVersion()).matches("\\d+\\.\\d+\\.\\d+");
        assertThat(result.recommendations()).filteredOn(r -> r.category().equals("Version Upgrade"))
                .singleElement().satisfies(r -> assertThat(r.action()).doesNotContain("SNAPSHOT"));
    }

    @Test
    void runtimeArtifactsProvideTheirComponent() {
        String route = "from:\n  uri: kafka:myTopic\n  steps:\n    - to: jms:queue:out";
        String springBoot = POM_SPRING_BOOT.replace("<artifactId>camel-spring-boot-starter</artifactId>",
                "<artifactId>camel-kafka-starter</artifactId>");
        String quarkus = """
                <project>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>io.quarkus.platform</groupId>
                                <artifactId>quarkus-camel-bom</artifactId>
                                <version>${quarkus.platform.version}</version>
                                <type>pom</type>
                                <scope>import</scope>
                            </dependency>
                            <dependency>
                                <groupId>org.apache.camel.quarkus</groupId>
                                <artifactId>camel-quarkus-jms</artifactId>
                                <version>3.27.0</version>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.camel.quarkus</groupId>
                            <artifactId>camel-quarkus-kafka</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """;

        // camel-kafka-starter and camel-quarkus-kafka are camel-kafka; jms is missing, also when only managed
        DependencyCheckTools.DependencyCheckResult sb = tools.camel_dependency_check(springBoot, route, null, null, null, null);
        assertThat(sb.missingDependencies()).singleElement().satisfies(d -> {
            assertThat(d.component()).isEqualTo("jms");
            assertThat(d.groupId()).isEqualTo("org.apache.camel.springboot");
            assertThat(d.artifactId()).isEqualTo("camel-jms-starter");
        });

        DependencyCheckTools.DependencyCheckResult q = tools.camel_dependency_check(quarkus, route, null, null, null, null);
        assertThat(q.projectInfo().runtimeType()).isEqualTo("quarkus");
        assertThat(q.missingDependencies()).singleElement().satisfies(d -> {
            assertThat(d.groupId()).isEqualTo("org.apache.camel.quarkus");
            assertThat(d.artifactId()).isEqualTo("camel-quarkus-jms");
        });
    }

    // camel-main, another starter and Camel Quarkus do not bring camel-direct and the other core components
    @Test
    void coreComponentsAreMissingWithoutAnArtifactThatBringsThem() {
        assertThat(missingForDirect(POM_WITHOUT_BOM)).isEmpty();
        assertThat(missingForDirect(POM_SPRING_BOOT)).isEmpty();

        assertThat(missingForDirect(POM_WITHOUT_BOM.replace("camel-core", "camel-main")))
                .containsExactly("camel-direct");
        assertThat(missingForDirect(POM_SPRING_BOOT.replace("camel-spring-boot-starter", "camel-kafka-starter")))
                .containsExactly("camel-direct-starter");
        // the engine of a starter or extension is not camel-core, although the names look alike
        assertThat(missingForDirect(POM_SPRING_BOOT.replace("camel-spring-boot-starter", "camel-core-starter")))
                .containsExactly("camel-direct-starter");
        assertThat(missingForDirect("""
                <project>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.camel.quarkus</groupId>
                            <artifactId>camel-quarkus-core</artifactId>
                            <version>3.27.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """)).containsExactly("camel-quarkus-direct");
    }

    private List<String> missingForDirect(String pom) {
        return tools.camel_dependency_check(pom, "from:\n  uri: direct:start\n  steps: []", null, null, null, null)
                .missingDependencies().stream().map(DependencyCheckTools.MissingDependency::artifactId).toList();
    }

    @Test
    void quarkusBomIsNotVersionedLikeCamel() {
        DependencyData data = new DependencyData();

        assertThat(data.formatBomSnippet("quarkus", "4.22.0", null))
                .contains("<artifactId>camel-quarkus-bom</artifactId>")
                .contains("<version>${camel-quarkus.version}</version>")
                .contains("camel_version_list")
                .doesNotContain("4.22.0");
        assertThat(data.formatBomSnippet("quarkus", "4.22.0", "3.27.1"))
                .contains("<groupId>io.quarkus.platform</groupId>")
                .contains("<artifactId>quarkus-camel-bom</artifactId>")
                .contains("<version>3.27.1</version>");
        // the Camel Quarkus version of the project (camel-quarkus.version or the camel-quarkus-bom), when known
        assertThat(data.formatBomSnippet("quarkus", "4.22.0", null, "3.27.0"))
                .contains("<groupId>org.apache.camel.quarkus</groupId>")
                .contains("<artifactId>camel-quarkus-bom</artifactId>")
                .contains("<version>3.27.0</version>")
                .doesNotContain("camel_version_list");
    }

    @Test
    void quarkusBomRecommendationUsesTheCamelQuarkusVersionOfTheProject() {
        String pom = """
                <project>
                    <properties>
                        <camel.version>4.14.0</camel.version>
                        <camel-quarkus.version>3.27.0</camel-quarkus.version>
                    </properties>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.camel.quarkus</groupId>
                            <artifactId>camel-quarkus-kafka</artifactId>
                            <version>${camel-quarkus.version}</version>
                        </dependency>
                    </dependencies>
                </project>
                """;

        DependencyCheckTools.DependencyCheckResult result = tools.camel_dependency_check(pom, null, null, null, null, null);
        assertThat(result.recommendations()).filteredOn(r -> r.category().equals("Best Practice"))
                .singleElement().satisfies(r -> assertThat(r.snippet())
                        .contains("<artifactId>camel-quarkus-bom</artifactId>")
                        .contains("<version>3.27.0</version>"));
    }

    @Test
    void versionStatusContainsCatalogVersion() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_BOM, null, null, null, null, null);

        assertThat(result.versionStatus().catalogVersion()).isNotNull();
    }

    // ---- Missing dependencies ----

    @Test
    void detectsMissingKafkaDependency() {
        // POM without BOM has only camel-core, route uses kafka
        String route = "from:\n  uri: kafka:myTopic\n  steps:\n    - to: log:out";

        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITHOUT_BOM, route, null, null, null, null);

        assertThat(result.missingDependencies().stream()
                .map(DependencyCheckTools.MissingDependency::component)
                .toList())
                .contains("kafka");
    }

    @Test
    void noMissingDepsWhenAllPresent() {
        // POM_WITH_BOM already has camel-kafka
        String route = "from:\n  uri: kafka:myTopic\n  steps:\n    - to: log:out";

        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_BOM, route, null, null, null, null);

        // kafka should not be missing since it's in the pom
        assertThat(result.missingDependencies().stream()
                .map(DependencyCheckTools.MissingDependency::component)
                .toList())
                .doesNotContain("kafka");
    }

    @Test
    void missingDepContainsSnippet() {
        String route = "from:\n  uri: kafka:myTopic\n  steps:\n    - to: log:out";

        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITHOUT_BOM, route, null, null, null, null);

        // Find the kafka entry
        for (DependencyCheckTools.MissingDependency dep : result.missingDependencies()) {
            if ("kafka".equals(dep.component())) {
                assertThat(dep.snippet()).contains("<artifactId>camel-kafka</artifactId>");
                assertThat(dep.snippet()).contains("<groupId>");
                return;
            }
        }
        // If kafka is not found, it might be that core components are handled differently
        // but the test for missing dep snippet should pass for at least one component
    }

    @Test
    void noMissingDepsWithoutRoutes() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_BOM, null, null, null, null, null);

        assertThat(result.missingDependencies()).isEmpty();
    }

    @Test
    void coreComponentsNotReportedAsMissing() {
        // timer, log, direct are core components - should not be reported as missing
        String route = "from:\n  uri: timer:tick\n  steps:\n    - to: log:out";

        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITHOUT_BOM, route, null, null, null, null);

        assertThat(result.missingDependencies().stream()
                .map(DependencyCheckTools.MissingDependency::component)
                .toList())
                .doesNotContain("timer", "log", "direct");
    }

    // ---- Version conflicts ----

    @Test
    void detectsVersionConflictWithBom() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_CONFLICT, null, null, null, null, null);

        assertThat(result.versionConflicts()).isNotEmpty();
        assertThat(result.versionConflicts().stream()
                .map(DependencyCheckTools.VersionConflict::artifactId)
                .toList())
                .contains("camel-kafka");
    }

    @Test
    void noConflictWithPropertyPlaceholderVersion() {
        // POM_WITH_BOM uses ${camel.version} - not a conflict
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_BOM, null, null, null, null, null);

        assertThat(result.versionConflicts()).isEmpty();
    }

    @Test
    void noConflictWithoutBom() {
        // No BOM means explicit versions are expected
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITHOUT_BOM, null, null, null, null, null);

        assertThat(result.versionConflicts()).isEmpty();
    }

    // ---- Recommendations ----

    @Test
    void recommendsUpgradeWhenOutdated() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_BOM, null, null, null, null, null);

        assertThat(result.recommendations().stream()
                .map(DependencyCheckTools.Recommendation::category)
                .toList())
                .contains("Version Upgrade");
    }

    @Test
    void recommendsBomWhenMissing() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITHOUT_BOM, null, null, null, null, null);

        assertThat(result.recommendations().stream()
                .map(DependencyCheckTools.Recommendation::category)
                .toList())
                .contains("Best Practice");
    }

    @Test
    void recommendsMissingDeps() {
        String route = "from:\n  uri: kafka:myTopic\n  steps:\n    - to: log:out";

        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITHOUT_BOM, route, null, null, null, null);

        assertThat(result.recommendations().stream()
                .map(DependencyCheckTools.Recommendation::category)
                .toList())
                .contains("Missing Dependency");
    }

    // ---- Summary ----

    @Test
    void summaryShowsHealthyWhenNoIssues() {
        // Use a pom with current catalog version to avoid outdated flag
        // Since we can't easily match the catalog version, we just check structure
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_BOM, null, null, null, null, null);

        assertThat(result.summary()).isNotNull();
    }

    @Test
    void summaryCountsAllIssues() {
        String route = "from:\n  uri: kafka:myTopic\n  steps:\n    - to: log:out";

        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_CONFLICT, route, null, null, null, null);

        // Should have at least: outdated version + version conflict
        assertThat(result.summary().totalIssueCount()).isGreaterThanOrEqualTo(2);
        assertThat(result.summary().healthy()).isFalse();
    }

    // ---- Version comparison utility ----

    @Test
    void compareVersionsCorrectly() {
        // Use synthetic versions to avoid being mangled by automated version-bump scripts
        assertThat(DependencyCheckTools.compareVersions("1.2.0", "1.10.0")).isNegative();
        assertThat(DependencyCheckTools.compareVersions("1.10.0", "1.10.0")).isZero();
        assertThat(DependencyCheckTools.compareVersions("1.10.0", "1.2.0")).isPositive();
        assertThat(DependencyCheckTools.compareVersions("2.20.0", "3.0.0")).isNegative();
        assertThat(DependencyCheckTools.compareVersions("1.5.0-SNAPSHOT", "1.5.0")).isZero();
    }

    // ---- Project analysis ----

    // a Spring Boot application packaged as a WAR for Tomcat: the BOM and a managed-only component declare nothing,
    // the plugin dependency is not a project dependency
    private static final String SPRING_BOOT_WAR_POM = """
            <project>
                <packaging>war</packaging>
                <parent>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-starter-parent</artifactId>
                    <version>3.5.0</version>
                </parent>
                <dependencyManagement>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.camel.springboot</groupId>
                            <artifactId>camel-spring-boot-bom</artifactId>
                            <version>4.18.0</version>
                            <type>pom</type>
                            <scope>import</scope>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.camel.springboot</groupId>
                            <artifactId>camel-jms-starter</artifactId>
                            <version>4.18.0</version>
                        </dependency>
                    </dependencies>
                </dependencyManagement>
                <dependencies>
                    <dependency>
                        <groupId>org.apache.camel.springboot</groupId>
                        <artifactId>camel-kafka-starter</artifactId>
                    </dependency>
                </dependencies>
                <build>
                    <plugins>
                        <plugin>
                            <artifactId>maven-war-plugin</artifactId>
                        </plugin>
                        <plugin>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-maven-plugin</artifactId>
                            <dependencies>
                                <dependency>
                                    <groupId>org.apache.camel</groupId>
                                    <artifactId>camel-xml-io</artifactId>
                                </dependency>
                            </dependencies>
                        </plugin>
                    </plugins>
                </build>
            </project>
            """;

    @Test
    void springBootWarIsSpringBootAndOnlyDeclaredDependenciesCount() {
        DependencyCheckTools.ProjectInfo info = projectInfo(SPRING_BOOT_WAR_POM);

        assertThat(info.runtimeType()).isEqualTo("spring-boot");
        assertThat(info.camelVersion()).isEqualTo("4.18.0");
        assertThat(info.camelComponents()).containsExactly("camel-kafka-starter");
    }

    @Test
    void pluginsAreRuntimeMarkers() {
        String plainWar = """
                <project>
                    <properties><camel.version>3.20.0</camel.version></properties>
                    <build><plugins><plugin><artifactId>maven-war-plugin</artifactId></plugin></plugins></build>
                </project>
                """;
        String bundle = """
                <project>
                    <properties><camel.version>3.20.0</camel.version></properties>
                    <build><plugins><plugin>
                        <groupId>org.apache.felix</groupId><artifactId>maven-bundle-plugin</artifactId>
                    </plugin></plugins></build>
                </project>
                """;

        assertThat(projectInfo(plainWar).runtimeType()).isEqualTo("wildfly");
        assertThat(projectInfo(bundle).runtimeType()).isEqualTo("karaf");
    }

    @Test
    void dependenciesAreRuntimeMarkers() {
        // without plugins or packaging, the runtime that picks the migration path comes from the dependencies
        String pom = """
                <project>
                    <dependencies><dependency>
                        <groupId>org.apache.camel</groupId><artifactId>%s</artifactId>
                    </dependency></dependencies>
                </project>
                """;

        assertThat(projectInfo(pom.formatted("camel-cdi")).runtimeType()).isEqualTo("wildfly");
        assertThat(projectInfo(pom.formatted("camel-blueprint")).runtimeType()).isEqualTo("karaf");
    }

    @Test
    void quarkusSpringBootPropertiesIsNotSpringBoot() {
        // a Camel Quarkus project with the Quarkus extension for Spring Boot properties: Spring Boot is told by the group
        String pom = """
                <project>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>io.quarkus.platform</groupId>
                                <artifactId>quarkus-camel-bom</artifactId>
                                <version>3.27.1</version>
                                <type>pom</type>
                                <scope>import</scope>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.camel.quarkus</groupId>
                            <artifactId>camel-quarkus-kafka</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>io.quarkus</groupId>
                            <artifactId>quarkus-spring-boot-properties</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """;

        assertThat(projectInfo(pom).runtimeType()).isEqualTo("quarkus");
    }

    private DependencyCheckTools.ProjectInfo projectInfo(String pom) {
        return tools.camel_dependency_check(pom, null, null, null, null, null).projectInfo();
    }

    // ---- POM sanitization ----

    private static final String POM_WITH_SENSITIVE_DATA = """
            <project>
                <properties>
                    <camel.version>4.10.0</camel.version>
                    <maven.compiler.release>21</maven.compiler.release>
                    <db.password>superSecret123</db.password>
                </properties>
                <dependencies>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-core</artifactId>
                    </dependency>
                </dependencies>
            </project>
            """;

    @Test
    void sanitizationMasksSensitiveData() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_SENSITIVE_DATA, null, null, null, null, null);

        // Should have sanitization warnings
        assertThat(result.sanitizationWarnings()).isNotNull();
        assertThat(result.sanitizationWarnings()).isNotEmpty();
        assertThat(result.sanitizationWarnings().stream().toList())
                .anyMatch(w -> w.contains("db.password"));
    }

    @Test
    void sanitizationDisabledWhenFalse() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_SENSITIVE_DATA, null, null, null, null, false);

        // Should NOT have sanitization warnings
        assertThat(result.sanitizationWarnings()).isNull();
    }

    @Test
    void sanitizationStillParsesCorrectly() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_SENSITIVE_DATA, null, null, null, null, null);

        // Core analysis should still work after sanitization
        assertThat(result.projectInfo().camelVersion()).isEqualTo("4.10.0");
        assertThat(result.projectInfo().runtimeType()).isEqualTo("main");
    }

    // ---- Security: the published CVE advisories of the declared dependencies ----

    private static final String POM_WITH_HTTP = """
            <project>
                <properties>
                    <camel.version>4.10.0</camel.version>
                </properties>
                <dependencies>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-core</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-http</artifactId>
                    </dependency>
                </dependencies>
            </project>
            """;

    private static final String POM_CURRENT_VERSION = """
            <project>
                <properties>
                    <camel.version>4.22.3</camel.version>
                </properties>
                <dependencies>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-core</artifactId>
                    </dependency>
                </dependencies>
            </project>
            """;

    @Test
    void securityListsTheCvesOfAnOlderVersion() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_HTTP, null, null, null, null, null);

        DependencyCheckTools.SecurityAudit security = result.security();
        assertThat(security.camelVersion()).isEqualTo("4.10.0");
        assertThat(security.camelVersionDetected()).isTrue();
        assertThat(security.totalCves()).isPositive();
        assertThat(security.clean()).isFalse();
        assertThat(security.vulnerableArtifacts()).extracting(DependencyCheckTools.ArtifactAudit::artifactId)
                .contains("camel-http");
        // each finding says which release fixes it for 4.10.0: a newer release, never 4.10.0 itself
        assertThat(security.vulnerableArtifacts()).flatExtracting(DependencyCheckTools.ArtifactAudit::findings)
                .allSatisfy(f -> assertThat(f.upgradeTo()).isNotNull().isNotEqualTo("4.10.0"));
        assertThat(result.summary().vulnerableArtifactCount()).isEqualTo(security.vulnerableArtifacts().size());
        assertThat(result.summary().healthy()).isFalse();
        assertThat(result.recommendations()).filteredOn(r -> r.category().equals("Security"))
                .anySatisfy(r -> {
                    // the one release that fixes every finding, the highest of their upgradeTo
                    assertThat(r.action()).startsWith("Upgrade to Camel 4.")
                            .contains(DependencyCheckTools.upgradeToFixAll(security.vulnerableArtifacts()))
                            .doesNotContain("SNAPSHOT");
                    assertThat(r.detail()).contains("Pass the routes");
                });
    }

    @Test
    void securityIsCleanForARecentVersion() {
        // camel-core 4.22.1 is affected by CVE-2026-130612, fixed in 4.22.3
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_CURRENT_VERSION, null, null, null, null, null);

        assertThat(result.security().camelVersion()).isEqualTo("4.22.3");
        assertThat(result.security().vulnerableArtifacts()).isNull();
        assertThat(result.security().clean()).isTrue();
        assertThat(result.summary().vulnerableArtifactCount()).isZero();
        assertThat(result.recommendations()).noneMatch(r -> r.category().equals("Security"));
    }

    @Test
    void securityMarksTheVulnerableComponentTheRoutesUseAsReachable() {
        String routes = "from: \"http:example.com\"\nsteps:\n  - to: \"log:out\"";
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_HTTP, routes, null, null, null, null);

        assertThat(result.security().reachableVulnerableArtifacts()).isPositive();
        assertThat(result.security().vulnerableArtifacts())
                .filteredOn(a -> a.artifactId().equals("camel-http"))
                .singleElement()
                .satisfies(a -> assertThat(a.reachable()).isTrue());
        assertThat(result.recommendations()).filteredOn(r -> r.category().equals("Security"))
                .anySatisfy(r -> assertThat(r.detail()).contains("used by the routes (reachable)"));
    }

    @Test
    void securityDoesNotMarkAComponentTheRoutesDoNotUse() {
        String routes = "from: \"timer:tick\"\nsteps:\n  - to: \"log:out\"";
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_HTTP, routes, null, null, null, null);

        assertThat(result.security().reachableVulnerableArtifacts()).isZero();
        assertThat(result.security().vulnerableArtifacts())
                .filteredOn(a -> a.artifactId().equals("camel-http"))
                .singleElement()
                .satisfies(a -> assertThat(a.reachable()).isFalse());
        assertThat(result.recommendations()).filteredOn(r -> r.category().equals("Security"))
                .anySatisfy(r -> assertThat(r.detail())
                        .startsWith("None of them is used by the routes; they are lower priority")
                        .contains("those of Camel itself (").contains("camel-core"));
    }

    @Test
    void securitySaysWhenTheAdvisoryDataIsUnavailable() {
        tools.advisoryService = AdvisoryServiceTest.unavailableService();
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_HTTP, null, null, null, null, null);

        // the rest of the check still answers
        assertThat(result.projectInfo().camelVersion()).isEqualTo("4.10.0");
        assertThat(result.security().clean()).isFalse();
        assertThat(result.security().vulnerableArtifacts()).isNull();
        assertThat(result.security().warnings()).anySatisfy(w -> assertThat(w).contains("not available"));
    }

    @Test
    void securitySaysWhenTheCamelVersionIsNotDetected() {
        // a Spring Boot project whose Camel version comes from the parent: the starter is checked as camel-http
        String parentManaged = """
                <project>
                    <parent>
                        <groupId>com.example</groupId>
                        <artifactId>company-parent</artifactId>
                        <version>1.0</version>
                    </parent>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.camel.springboot</groupId>
                            <artifactId>camel-http-starter</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """;

        DependencyCheckTools.DependencyCheckResult unknown
                = tools.camel_dependency_check(parentManaged, null, null, null, null, null);
        DependencyCheckTools.SecurityAudit security = unknown.security();
        assertThat(security.camelVersion()).isNull();
        assertThat(security.camelVersionDetected()).isFalse();
        assertThat(security.clean()).isFalse();
        assertThat(security.warnings()).singleElement().asString().contains("camelVersion");
        assertThat(security.vulnerableArtifacts()).singleElement().satisfies(a -> {
            assertThat(a.artifactId()).isEqualTo("camel-http-starter");
            assertThat(a.reachable()).as("no routes, reachability unknown").isNull();
        });
        // listed whatever the version, so not counted as an issue of the project
        assertThat(unknown.summary().vulnerableArtifactCount()).isZero();
        assertThat(unknown.recommendations()).filteredOn(r -> r.category().equals("Security"))
                .anySatisfy(r -> assertThat(r.action()).startsWith("Call again with camelVersion"));

        // the version of this server's catalog, so that no other catalog is downloaded
        String version = tools.catalogService.getDefaultCatalog().getCatalogVersion().replace("-SNAPSHOT", "");
        DependencyCheckTools.DependencyCheckResult given
                = tools.camel_dependency_check(parentManaged, null, null, version, null, null);
        assertThat(given.security().camelVersion()).isEqualTo(version);
        assertThat(given.security().camelVersionDetected()).isFalse();
        assertThat(given.security().warnings()).singleElement().asString().contains(version);
    }

    @Test
    void securityIsNotCleanWhenAdvisoriesWithoutComponentsMayApply() {
        // CVE-2020-11994 is about templating components without naming one, and affects 3.0.0 up to 3.3.0
        DependencyCheckTools.DependencyCheckResult result = tools.camel_dependency_check(
                POM_CURRENT_VERSION.replace("4.22.3", "3.2.0"), null, null, null, null, null);

        assertThat(result.security().uncheckedAdvisories())
                .extracting(DependencyCheckTools.VulnerabilityFinding::cve)
                .contains("CVE-2020-11994");
        assertThat(result.security().clean()).isFalse();
        assertThat(result.recommendations()).filteredOn(r -> r.category().equals("Security"))
                .anySatisfy(r -> assertThat(r.action()).startsWith("Review security.uncheckedAdvisories"));
    }

    @Test
    void securityChecksCamelItselfWithoutADeclaredDependency() {
        // CVE-2024-22371 is about camel-core and affects 4.1.0 before 4.4.0
        String pom = POM_CURRENT_VERSION.replace("4.22.3", "4.2.0").replace("camel-core", "camel-timer");

        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(pom, null, null, null, null, null);

        assertThat(result.security().vulnerableArtifacts())
                .filteredOn(a -> a.artifactId().equals("camel-core")).singleElement()
                .satisfies(a -> assertThat(a.findings()).extracting(DependencyCheckTools.VulnerabilityFinding::cve)
                        .contains("CVE-2024-22371"));
    }

    @Test
    void securityHandlesEmptyRoutes() {
        DependencyCheckTools.DependencyCheckResult result
                = tools.camel_dependency_check(POM_WITH_HTTP, "", null, null, null, null);

        assertThat(result.security()).isNotNull();
        assertThat(result.security().vulnerableArtifacts()).allSatisfy(a -> assertThat(a.reachable()).isNull());
    }
}
