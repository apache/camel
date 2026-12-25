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
import java.util.List;
import java.util.Set;

import org.apache.camel.dsl.jbang.run.common.CamelHome;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.tooling.maven.MavenGav;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The dependencies of an integration through the Java API, without the CLI: the dependencies of the run come from a
 * resolver that writes the run settings, as the silent run of camel-jbang-core does.
 */
class ProjectDependenciesTest {

    // the home of the CLI, where an export locks its work directory
    @TempDir
    Path home;
    private Path previousHome;

    @TempDir
    Path dir;

    private final DependencyResolver resolver = request -> {
        String route = request.files.stream().filter(f -> f.endsWith(".yaml")).findFirst().orElseThrow();
        Path settings = request.workDir.resolve(ExportHelper.RUN_SETTINGS_FILE);
        Files.createDirectories(settings.getParent());
        Files.writeString(settings, """
                %s
                dependency=camel:timer
                dependency=camel:log
                """.formatted(ExportHelper.propertyLine("camel.main.routesIncludePattern", "file:" + route)));
        return 0;
    };

    private final StringPrinter printer = new StringPrinter();

    @BeforeEach
    void useHome() {
        previousHome = CamelHome.getHomeDir();
        CamelHome.useHomeDir(home.toString());
    }

    @AfterEach
    void restoreHome() {
        CamelHome.useHomeDir(previousHome.toString());
    }

    @Test
    void resolvesTheDependenciesOfCamelMain() throws Exception {
        ExportRequest request = request(writeRoute(dir));
        request.camelVersion = "4.11.0";

        ProjectDependencies.Result result = dependencies().resolve(request);

        assertThat(result.getExitCode()).as(printer.getOutput()).isZero();
        List<String> gavs = result.getDependencies().stream().map(MavenGav::toString).toList();
        // sorted with camel-main first, with the version of the Camel BOM
        assertThat(gavs.get(0)).isEqualTo("org.apache.camel:camel-main:4.11.0");
        assertThat(gavs).contains("org.apache.camel:camel-timer:4.11.0", "org.apache.camel:camel-log:4.11.0")
                // no logging framework
                .noneMatch(gav -> gav.startsWith("org.apache.logging.log4j:"));
        // the temporary project is in the work directory of the request, and it is deleted
        assertThat(request.exportDir).isEqualTo(request.workDir.resolve("export").toString());
        assertThat(request.workDir.resolve("export")).doesNotExist();
        assertThat(request.gav).isEqualTo(ProjectDependencies.DEFAULT_GAV);
    }

    @Test
    void takesTheRuntimeAndVersionsFromApplicationProperties() throws Exception {
        Path project = Files.createDirectories(dir.resolve("project"));
        writeRoute(project);
        Files.writeString(project.resolve("application.properties"), """
                camel.jbang.gav=com.acme:hello:2.0
                camel.jbang.camel-version=4.10.0
                """);
        ExportRequest request = request(project);
        request.runtime = null;

        ProjectDependencies dependencies = dependencies();
        Path baseDir = dependencies.prepare(request);

        assertThat(baseDir).isEqualTo(project);
        // the directory is the directory of the files
        assertThat(request.files).map(Path::of).containsExactly(project.resolve("application.properties"),
                project.resolve("hello.camel.yaml"));
        assertThat(request.runtime).isEqualTo(RuntimeType.main);
        assertThat(request.gav).isEqualTo("com.acme:hello:2.0");
        assertThat(request.camelVersion).isEqualTo("4.10.0");

        ProjectDependencies.Result result = dependencies.resolve(baseDir, request);
        assertThat(result.getExitCode()).as(printer.getOutput()).isZero();
        assertThat(result.getDependencies()).map(MavenGav::toString).contains("org.apache.camel:camel-main:4.10.0");
    }

    @Test
    void commandLineVersionsWinOverApplicationProperties() throws Exception {
        // the versions of the file won although they were given on the command line (CAMEL-28004)
        Path project = Files.createDirectories(dir.resolve("project"));
        writeRoute(project);
        Files.writeString(project.resolve("application.properties"), """
                camel.jbang.camel-version=4.10.0
                camel.jbang.javaVersion=17
                camel.jbang.kameletsVersion=4.10.1
                """);
        ExportRequest request = request(project);
        request.camelVersion = "4.18.0";
        request.javaVersion = "25";
        request.givenOptions = Set.of("camel-version", "java-version");

        dependencies().prepare(request);

        assertThat(request.camelVersion).isEqualTo("4.18.0");
        assertThat(request.javaVersion).isEqualTo("25");
        // not given, so the file sets it
        assertThat(request.kameletsVersion).isEqualTo("4.10.1");
    }

    @Test
    void keepsTheScopeOfTheDependencies() throws Exception {
        ExportRequest request = request(writeRoute(dir));
        request.camelVersion = "4.11.0";

        ProjectDependencies.Result result = new ProjectDependencies(
                new ExportContext().withPrinter(printer).withDependencyResolver(resolverWith(
                        "camel:log",
                        "mvn@runtime:org.apache.camel:camel-timer",
                        "mvn@test:org.example:test-only:1.0")))
                .resolve(request);

        assertThat(result.getExitCode()).as(printer.getOutput()).isZero();
        List<MavenGav> gavs = result.getDependencies();
        // without a scope
        assertThat(gavs).filteredOn(gav -> "camel-log".equals(gav.getArtifactId()))
                .singleElement().extracting(MavenGav::getScope).isNull();
        // with the scope of the dependency
        assertThat(gavs).filteredOn(gav -> "camel-timer".equals(gav.getArtifactId()))
                .singleElement().extracting(MavenGav::getScope).isEqualTo("runtime");
        // the test scope is not a dependency of the integration
        assertThat(gavs).noneMatch(gav -> "test-only".equals(gav.getArtifactId()));
    }

    @Test
    void failsForAFileThatDoesNotExist() throws Exception {
        ExportRequest request = request(dir.resolve("missing.camel.yaml"));

        ProjectDependencies.Result result = dependencies().resolve(request);

        assertThat(result.getExitCode()).isEqualTo(66);
        assertThat(result.getDependencies()).isEmpty();
        assertThat(request.workDir.resolve("export")).doesNotExist();
    }

    @Test
    void skipsTheLoggingFramework() {
        assertThat(ProjectDependencies.isSkipped("org.apache.logging.log4j", "log4j-core")).isTrue();
        assertThat(ProjectDependencies.isSkipped("org.fusesource.jansi", "jansi")).isTrue();
        assertThat(ProjectDependencies.isSkipped("org.apache.camel", "camel-main")).isFalse();
    }

    private static DependencyResolver resolverWith(String... dependencies) {
        return request -> {
            String route = request.files.stream().filter(f -> f.endsWith(".yaml")).findFirst().orElseThrow();
            Path settings = request.workDir.resolve(ExportHelper.RUN_SETTINGS_FILE);
            Files.createDirectories(settings.getParent());
            StringBuilder sb = new StringBuilder("camel.main.routesIncludePattern=file:" + route + "\n");
            for (String dependency : dependencies) {
                sb.append("dependency=").append(dependency).append("\n");
            }
            Files.writeString(settings, sb.toString());
            return 0;
        };
    }

    private ProjectDependencies dependencies() {
        return new ProjectDependencies(new ExportContext().withPrinter(printer).withDependencyResolver(resolver));
    }

    private ExportRequest request(Path file) {
        ExportRequest request = new ExportRequest();
        request.files.add(file.toString());
        request.runtime = RuntimeType.main;
        request.workDir = dir.resolve("work");
        request.mavenWrapper = false;
        request.quiet = true;
        return request;
    }

    private static Path writeRoute(Path directory) throws Exception {
        Path route = directory.resolve("hello.camel.yaml");
        Files.writeString(route, """
                - from:
                    uri: timer:hello
                    steps:
                      - to: log:hello
                """);
        return route;
    }
}
