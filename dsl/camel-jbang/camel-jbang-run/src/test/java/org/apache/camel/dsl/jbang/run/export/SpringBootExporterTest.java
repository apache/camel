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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class SpringBootExporterTest {

    private static final String LEGACY_TEMPLATE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>{{ .GroupId }}</groupId>
                <artifactId>{{ .ArtifactId }}</artifactId>
                <version>{{ .Version }}</version>
                <properties>
                    <java.version>{{ .JavaVersion }}</java.version>
                    <spring-boot.version>{{ .SpringBootVersion }}</spring-boot.version>
                    <camel-spring-boot.version>{{ .CamelSpringBootVersion }}</camel-spring-boot.version>
                </properties>
            {{ .MavenRepositories }}
                <dependencies>
            {{ .CamelDependencies }}
                </dependencies>
            </project>
            """;

    @TempDir
    Path baseDir;

    @Test
    public void shouldNotDuplicateExposedActuatorEndpoints() {
        Assertions.assertEquals("camel", SpringBootExporter.exposeActuatorEndpoints(null, "camel"));
        Assertions.assertEquals("health,camel", SpringBootExporter.exposeActuatorEndpoints("health, camel", "camel"));
        Assertions.assertEquals("hawtio,jolokia,camel",
                SpringBootExporter.exposeActuatorEndpoints("hawtio,jolokia", "hawtio", "jolokia", "camel"));
        Assertions.assertEquals("*", SpringBootExporter.exposeActuatorEndpoints("*", "camel"));
    }

    @Test
    public void shouldKeepPropertyPlaceholderOfDependencyVersion() {
        String pom = processLegacyPomTemplate("1.0", null,
                Set.of("mvn@test:org.citrusframework:citrus-base:${citrus.version}"));

        assertThat(pom)
                .contains("<artifactId>citrus-base</artifactId>")
                .contains("<version>${citrus.version}</version>")
                .contains("<scope>test</scope>")
                .doesNotContain("{{ .CamelDependencies }}");
    }

    @Test
    public void shouldPointSystemPathOfLocalJarToProjectBaseDir() {
        String pom = processLegacyPomTemplate("1.0", null, Set.of("lib:my-lib-1.2.jar"));

        assertThat(pom)
                .contains("<scope>system</scope>")
                .contains("<systemPath>${project.basedir}/lib/my-lib-1.2.jar</systemPath>");
    }

    @Test
    public void shouldInsertValuesWithDollarAndBackslashAsTheyAre() {
        String pom = processLegacyPomTemplate("1.0-$1",
                "custom=https://repo.example.com/${repo.path}/a\\b", Set.of());

        assertThat(pom)
                .contains("<url>https://repo.example.com/${repo.path}/a\\b</url>")
                .contains("<version>1.0-$1</version>")
                .doesNotContain("{{ .");
    }

    @Test
    public void shouldKeepJasyptOptions() {
        // the camel-jasypt-starter reads the same camel.security.jasypt options as Camel Main
        ExportRequest request = new ExportRequest();
        request.baseDir = baseDir;
        request.camelSpringBootVersion = "4.25.0";
        SpringBootExporter exporter = new SpringBootExporter(request, new ExportContext());

        assertThat(exporter.applicationPropertyLine("camel.security.jasypt.password", "sysenv:CAMEL_ENCRYPTION_PASSWORD"))
                .startsWith("camel.security.jasypt.password=").endsWith("CAMEL_ENCRYPTION_PASSWORD");
        assertThat(exporter.applicationPropertyLine("camel.security.jasypt.earlyDecryptionEnabled", "true"))
                .isEqualTo("camel.security.jasypt.earlyDecryptionEnabled=true");
    }

    @ParameterizedTest
    @CsvSource({
            "camel.cluster.kubernetes.enabled, camel-kubernetes-cluster-service-starter",
            "camel.cluster.file.root, camel-file-cluster-service-starter",
            "camel.cluster.consul.url, camel-consul-cluster-service-starter",
            "camel.cluster.zookeeper.nodes, camel-zookeeper-cluster-service-starter",
            "camel.cluster.infinispan.hosts, camel-infinispan-cluster-service-starter",
            "camel.cluster.jgroups-raft.raftId, camel-jgroups-raft-cluster-service-starter",
            "camel.cluster.jgroupsRaft.raftId, camel-jgroups-raft-cluster-service-starter" })
    public void shouldAddStarterOfClusterService(String key, String starter) throws Exception {
        assertThat(resolveDependencies(key + "=x", "4.25.0"))
                .contains("mvn:org.apache.camel.springboot:" + starter);
    }

    @Test
    public void shouldNotAddOtherStarterOfClusterService() throws Exception {
        assertThat(resolveDependencies("camel.cluster.acme.foo=x\ncamel.component.file.foo=x", "4.25.0"))
                .noneMatch(d -> d.contains("cluster-service"));
        // the cluster services were in the starters of the components before 4.6
        assertThat(resolveDependencies("camel.cluster.kubernetes.enabled=true", "4.4.0"))
                .noneMatch(d -> d.contains("cluster-service"));
    }

    @ParameterizedTest
    @CsvSource({
            "camel.cluster.kubernetes.enabled, camel.cluster.kubernetes.enabled",
            "camel.cluster.kubernetes.clusterLabels[app], camel.cluster.kubernetes.clusterLabels[app]",
            "camel.cluster.kubernetes.namespace, camel.cluster.kubernetes.kubernetesNamespace",
            "camel.cluster.kubernetes.connection-timeout, camel.cluster.kubernetes.connectionTimeoutMillis",
            "camel.cluster.kubernetes.kubernetesResourceName, camel.cluster.kubernetes.configMapName",
            "camel.cluster.zookeeper.connectTimeout, camel.cluster.zookeeper.connectionTimeout",
            "camel.cluster.jgroups-raft.jgroupsConfig, camel.cluster.jgroups-raft.jgroupsRaftConfig",
            "camel.cluster.jgroupsRaft.jgroupsClusterName, camel.cluster.jgroups-raft.jgroupsRaftClusterName",
            "camel.cluster.infinispan.hosts, camel.cluster.infinispan.remote.hosts",
            "camel.cluster.infinispan.remote.hosts, camel.cluster.infinispan.remote.hosts",
            "camel.cluster.file.acquireLockDelay, camel.cluster.file.acquireLockDelay",
            "camel.cluster.acme.foo, camel.cluster.acme.foo" })
    public void shouldUseClusterServiceOptionsOfSpringBoot(String key, String expected) {
        SpringBootExporter exporter = exporter("4.25.0");

        assertThat(exporter.applicationPropertyLine(key, "x")).isEqualTo(expected + "=x");
    }

    private Set<String> resolveDependencies(String applicationProperties, String camelSpringBootVersion) throws Exception {
        Path settings = Files.createFile(baseDir.resolve("settings-" + UUID.randomUUID()));
        Path profile = Files.writeString(baseDir.resolve("application.properties"), applicationProperties);
        return exporter(camelSpringBootVersion).doResolveDependencies(settings, profile);
    }

    private SpringBootExporter exporter(String camelSpringBootVersion) {
        ExportRequest request = new ExportRequest();
        request.baseDir = baseDir;
        request.skipPlugins = true;
        request.camelVersion = camelSpringBootVersion;
        request.camelSpringBootVersion = camelSpringBootVersion;
        request.springBootVersion = "4.0.0";
        return new SpringBootExporter(request, new ExportContext());
    }

    private String processLegacyPomTemplate(String version, String repos, Set<String> deps) {
        ExportRequest request = new ExportRequest();
        request.baseDir = baseDir;
        request.camelVersion = "4.25.0";
        request.camelSpringBootVersion = "4.25.0";
        request.springBootVersion = "4.0.0";
        request.javaVersion = "21";

        SpringBootExporter exporter = new SpringBootExporter(request, new ExportContext());
        return exporter.processLegacyPomTemplate(LEGACY_TEMPLATE, new String[] { "org.example", "demo", version },
                repos, deps, new DefaultCamelCatalog());
    }
}
