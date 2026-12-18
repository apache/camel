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

import java.nio.file.Path;
import java.util.Set;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class ExportSpringBootTest {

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

    private String processLegacyPomTemplate(String version, String repos, Set<String> deps) {
        ExportSpringBoot export = new ExportSpringBoot(new CamelJBangMain());
        export.mavenResolver = new MavenResolverMixin();
        export.skipPlugins = true;
        export.exportBaseDir = baseDir;
        export.camelVersion = "4.22.3";
        export.camelSpringBootVersion = "4.22.3";
        export.springBootVersion = "3.5.0";
        export.javaVersion = "21";

        return export.processLegacyPomTemplate(LEGACY_TEMPLATE, new String[] { "org.example", "demo", version },
                repos, deps, new DefaultCamelCatalog());
    }
}
