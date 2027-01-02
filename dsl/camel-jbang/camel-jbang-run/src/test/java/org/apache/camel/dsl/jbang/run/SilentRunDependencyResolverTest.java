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
package org.apache.camel.dsl.jbang.run;

import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.PluginExporter;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.RuntimeUtil;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.dsl.jbang.run.export.ExportContext;
import org.apache.camel.dsl.jbang.run.export.ExportRequest;
import org.apache.camel.dsl.jbang.run.export.ProjectExporter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exports with the dependency resolver of this module, which this module's tests run without camel-jbang-core and aesh
 * on the classpath.
 */
class SilentRunDependencyResolverTest {

    @TempDir
    Path dir;

    private Path route;

    @BeforeEach
    void writeRoute() throws Exception {
        route = dir.resolve("hello.camel.yaml");
        Files.writeString(route, """
                - route:
                    from:
                      uri: timer:hello
                      steps:
                        - log:
                            message: Hello
                """);
    }

    @Test
    void exportsWithoutCamelJBangCore() throws Exception {
        assertThatThrownBy(() -> Class.forName("org.apache.camel.dsl.jbang.core.commands.Run"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("org.aesh.command.Command"))
                .isInstanceOf(ClassNotFoundException.class);

        ExportRequest request = request();
        StringPrinter printer = new StringPrinter();
        // the default resolver of the export
        ExportContext context = new ExportContext().withPrinter(printer);
        assertThat(context.getDependencyResolver()).isInstanceOf(SilentRunDependencyResolver.class);

        assertThat(new ProjectExporter(context).export(request)).as(printer.getOutput()).isZero();

        assertThat(dir.resolve("export/pom.xml")).content().contains("<artifactId>camel-timer</artifactId>");
        Path file = request.workDir.resolve(ExportHelper.RUN_SETTINGS_FILE);
        assertThat(file).content().contains("dependency=mvn\\:org.apache.camel\\:camel-timer");
        Properties settings = new Properties();
        RuntimeUtil.loadProperties(settings, file);
        assertThat(settings).containsEntry("camel.main.routesIncludePattern", "file:" + route);
    }

    private ExportRequest requestWithoutFiles() {
        ExportRequest request = request();
        request.files.clear();
        request.baseDir = dir;
        request.gav = "com.acme:hello:1.0";
        request.cleanExportDir = true;
        return request;
    }

    private static String export(ExportRequest request) throws Exception {
        StringPrinter printer = new StringPrinter();
        assertThat(new ProjectExporter(new ExportContext().withPrinter(printer)).export(request))
                .as(printer.getOutput()).isZero();
        return printer.getOutput();
    }

    @Test
    void anExportWithoutFilesHasTheRoutesOfTheDirectory() throws Exception {
        // CAMEL-29004: the application.properties was the only file of the export
        Files.writeString(dir.resolve("application.properties"), "my.key=1\n");

        export(requestWithoutFiles());

        Path resources = dir.resolve("export/src/main/resources");
        assertThat(resources.resolve("camel/hello.camel.yaml")).exists();
        assertThat(resources.resolve("application.properties")).content().contains("my.key=1");
        assertThat(dir.resolve("export/pom.xml")).content().contains("<artifactId>camel-timer</artifactId>");
    }

    @Test
    void anExportDoesNotUseTheManagementPort() throws Exception {
        try (ServerSocket used = new ServerSocket(0)) {
            ExportRequest request = requestWithoutFiles();
            request.applicationProperties = new String[] {
                    "camel.management.enabled=true", "camel.management.port=" + used.getLocalPort() };

            export(request);

            assertThat(dir.resolve("export/src/main/resources/application.properties")).content()
                    .contains("camel.management.port=" + used.getLocalPort());
            // found by the management server of the run
            assertThat(dir.resolve("export/pom.xml")).content()
                    .contains("<artifactId>camel-platform-http-main</artifactId>");
        }
    }

    @Test
    void anExportWithoutFilesDoesNotReuseAnEarlierExport() throws Exception {
        export(requestWithoutFiles());
        Files.writeString(dir.resolve("other.camel.yaml"), """
                - route:
                    from:
                      uri: seda:other
                      steps:
                        - log:
                            message: Hello
                """);
        ExportRequest request = requestWithoutFiles();
        request.observe = true;
        request.quiet = false;

        assertThat(export(request)).doesNotContain("Reusing existing run data");

        assertThat(dir.resolve("export/src/main/resources/camel")).isDirectoryContaining("glob:**/hello.camel.yaml")
                .isDirectoryContaining("glob:**/other.camel.yaml");
        assertThat(dir.resolve("export/pom.xml")).content().contains("<artifactId>camel-seda</artifactId>",
                "<artifactId>camel-observability-services</artifactId>");
    }

    @Test
    void anExportWithoutFilesExportsWhatWasLastRun() throws Exception {
        Files.writeString(dir.resolve("application.properties"), "my.key=1\n");
        Files.writeString(dir.resolve("other.camel.yaml"), "[]");
        ExportRequest request = requestWithoutFiles();
        request.quiet = false;
        // as camel run leaves it
        Files.createDirectories(request.workDir);
        Files.writeString(request.workDir.resolve(ExportHelper.RUN_SETTINGS_FILE), """
                camel.main.routesIncludePattern=file:%s
                dependency=mvn:org.apache.camel:camel-timer:4.25.0
                """.formatted(route));

        assertThat(export(request)).contains("Reusing existing run data: exporting what was last run");

        Path resources = dir.resolve("export/src/main/resources");
        assertThat(resources.resolve("camel/hello.camel.yaml")).exists();
        assertThat(resources.resolve("camel/other.camel.yaml")).doesNotExist();
        assertThat(resources.resolve("application.properties")).content().contains("my.key=1");
    }

    /**
     * CAMEL-29016: the run of a directory has a pattern as its routes, and the exported project had none.
     */
    @Test
    void anExportWithoutFilesHasTheRoutesOfTheDirectoryThatWasLastRun() throws Exception {
        Path app = dir.resolve("app");
        for (String name : List.of("top.camel.yaml", "sub/deep.camel.yaml", "old/old.camel.yaml", "target/built.camel.yaml")) {
            Path file = app.resolve(name);
            Files.createDirectories(file.getParent());
            Files.writeString(file, Files.readString(route));
        }
        Files.writeString(app.resolve("sub/data.yaml"), "a: 1\n");
        Files.writeString(app.resolve("application.properties"), "my.key=app\n");
        Files.writeString(dir.resolve("application.properties"), "my.key=other\n");
        ExportRequest request = requestWithoutFiles();
        request.quiet = false;
        // as camel run app --exclude=old/** leaves it
        Files.createDirectories(request.workDir);
        String location = "file:" + app.toString().replace('\\', '/');
        RunSettings settings = new RunSettings(request.workDir);
        settings.write(CamelJBangConstants.SOURCE_DIR, app.toString());
        settings.write("camel.main.routesIncludePattern", location + "/**?optional=true");
        settings.write("camel.main.routesExcludePattern", location + "/old/**");
        settings.write("dependency", "mvn:org.apache.camel:camel-timer:4.25.0");
        String before = Files.readString(settings.getFile());

        assertThat(export(request)).contains("Reusing existing run data: exporting what was last run");

        Path resources = dir.resolve("export/src/main/resources");
        assertThat(resources.resolve("camel")).isDirectoryContaining("glob:**/top.camel.yaml")
                .isDirectoryContaining("glob:**/deep.camel.yaml")
                .isDirectoryNotContaining("glob:**/{old,built}.camel.yaml")
                .isDirectoryNotContaining("glob:**/data.yaml");
        // the application properties of the directory, without the patterns of the run
        assertThat(resources.resolve("application.properties")).content().contains("my.key=app")
                .doesNotContain("routesIncludePattern").doesNotContain("routesExcludePattern");
        assertThat(dir.resolve("export/pom.xml")).content().contains("<artifactId>camel-timer</artifactId>");
        // the next export has the files that the directory has then
        assertThat(settings.getFile()).content().isEqualTo(before);
        Files.delete(app.resolve("top.camel.yaml"));

        ExportRequest next = requestWithoutFiles();
        export(next);

        assertThat(resources.resolve("camel")).isDirectoryContaining("glob:**/deep.camel.yaml")
                .isDirectoryNotContaining("glob:**/top.camel.yaml");
    }

    @Test
    void anExportWithoutFilesHasTheRoutesThatApplicationPropertiesNames() throws Exception {
        Files.writeString(dir.resolve("application.properties"),
                "camel.main.routesIncludePattern=file:" + route.toString().replace('\\', '/') + "\n");
        Files.writeString(dir.resolve("other.camel.yaml"), "[]");

        export(requestWithoutFiles());

        assertThat(dir.resolve("export/src/main/resources/camel/hello.camel.yaml")).exists();
        assertThat(dir.resolve("export/src/main/resources/camel/other.camel.yaml")).doesNotExist();
    }

    @Test
    void pluginsCustomizeTheSilentRunAndAddTheirDependencies() throws Exception {
        List<List<String>> customized = new CopyOnWriteArrayList<>();
        PluginExporter exporter = new PluginExporter() {
            @Override
            public Set<String> getDependencies(RuntimeType runtimeType) {
                return Set.of("camel:jackson");
            }

            @Override
            public boolean contributeRuntimeDependencies() {
                return true;
            }

            @Override
            public void addSourceFiles(Path buildDir, String packageName, Printer printer) {
                // noop
            }
        };
        ExportContext context = new ExportContext().withPrinter(new StringPrinter())
                .withPlugins(repos -> new ExportContext.ActivePlugins(
                        List.of((main, files) -> customized.add(files)), List.of(exporter)));
        ExportRequest request = request();

        assertThat(new SilentRunDependencyResolver().resolve(request, context)).isZero();

        assertThat(customized).containsExactly(List.of(route.toString()));
        assertThat(request.workDir.resolve(ExportHelper.RUN_SETTINGS_FILE)).content()
                .contains("camel.jbang.dependencies=camel\\:jackson");
    }

    @Test
    void aRouteThatDoesNotLoadIsGivenToTheStartFailureListener() throws Exception {
        Files.writeString(route, """
                - route:
                    from:
                      uri: timer:hello
                      steps:
                        - pollEnrich:
                            uri: file:./order.json
                """);
        List<Exception> failures = new CopyOnWriteArrayList<>();
        List<List<String>> runFiles = new CopyOnWriteArrayList<>();
        ExportContext context = new ExportContext().withPrinter(new StringPrinter())
                .withStartFailureListener((failure, files) -> {
                    failures.add(failure);
                    runFiles.add(files);
                });

        assertThatThrownBy(() -> new SilentRunDependencyResolver().resolve(request(), context)).isNotNull();

        assertThat(failures).hasSize(1);
        assertThat(runFiles).containsExactly(List.of(route.toString()));
    }

    @Test
    void aClipboardFileThatDoesNotExistIsNotFound() throws Exception {
        // camel run reads such a file from the clipboard; the export does not
        ExportRequest request = request();
        request.files.clear();
        request.files.add("clipboard.yaml");
        StringPrinter printer = new StringPrinter();

        assertThat(new SilentRunDependencyResolver().resolve(request, new ExportContext().withPrinter(printer)))
                .isEqualTo(RunPipeline.FILE_NOT_FOUND);
        assertThat(printer.getStderr()).contains("File does not exist: file:clipboard.yaml");
    }

    @Test
    void theSilentRunBootsWithTheProfileOfTheExport() throws Exception {
        // only the prod profile sends to a seda endpoint
        Path src = dir.resolve("profile");
        Files.createDirectories(src);
        Files.writeString(src.resolve("route.camel.yaml"), """
                - route:
                    from:
                      uri: timer:hello
                      steps:
                        - to:
                            uri: "{{target}}"
                """);
        Files.writeString(src.resolve("application.properties"), "target = log:hello\n");
        Files.writeString(src.resolve("application-prod.properties"), "target = seda:hello\n");

        ExportRequest prod = profileRequest(src, "prod");
        StringPrinter printer = new StringPrinter();
        assertThat(new ProjectExporter(new ExportContext().withPrinter(printer)).export(prod)).as(printer.getOutput())
                .isZero();
        assertThat(dir.resolve("export-prod/pom.xml")).content().contains("<artifactId>camel-seda</artifactId>");

        // without a profile the run boots with the dev profile, as camel run
        ExportRequest none = profileRequest(src, null);
        printer = new StringPrinter();
        assertThat(new ProjectExporter(new ExportContext().withPrinter(printer)).export(none)).as(printer.getOutput())
                .isZero();
        assertThat(dir.resolve("export-none/pom.xml")).content()
                .contains("<artifactId>camel-log</artifactId>")
                .doesNotContain("<artifactId>camel-seda</artifactId>");
    }

    @Test
    void theDefaultProdProfileFindsProductionDependenciesAndDoesNotFailSecurityChecks() throws Exception {
        Path src = dir.resolve("default-prod");
        Files.createDirectories(src);
        Files.writeString(src.resolve("hello.camel.yaml"), """
                - route:
                    from:
                      uri: timer:hello
                      steps:
                        - to:
                            uri: "{{target}}"
                """);
        Files.writeString(src.resolve("application.properties"), "target = log:hello\n");
        Files.writeString(src.resolve("application-prod.properties"),
                "target = seda:hello\ncamel.main.devConsoleEnabled=true\n");

        ExportRequest request = profileRequest(src, null);
        request.exportDir = dir.resolve("export-default-prod").toString();
        request.workDir = dir.resolve("work-default-prod");
        request.defaultProfile = "prod";
        assertThat(SilentRunDependencyResolver.toRunRequest(request).profile).isEqualTo("prod");
        StringPrinter printer = new StringPrinter();
        assertThat(new ProjectExporter(new ExportContext().withPrinter(printer)).export(request))
                .as(printer.getOutput()).isZero();

        assertThat(request.profile).isEqualTo("prod");
        assertThat(request.profileDefaulted).isTrue();
        assertThat(dir.resolve("export-default-prod/pom.xml")).content()
                .contains("<artifactId>camel-seda</artifactId>");
        assertThat(dir.resolve("export-default-prod/src/main/resources/application-prod.properties")).content()
                .contains("camel.main.devConsoleEnabled");
    }

    @Test
    void theSecurityPolicyOfTheProdProfileDoesNotFailTheExport() throws Exception {
        // the prod profile fails Camel on an insecure option, which is for running the project, not for exporting it
        Path src = dir.resolve("insecure");
        Files.createDirectories(src);
        Files.copy(route, src.resolve("hello.camel.yaml"));
        Files.writeString(src.resolve("application-prod.properties"), "camel.main.devConsoleEnabled = true\n");

        ExportRequest prod = profileRequest(src, "prod");
        StringPrinter printer = new StringPrinter();
        assertThat(new ProjectExporter(new ExportContext().withPrinter(printer)).export(prod)).as(printer.getOutput())
                .isZero();
        assertThat(dir.resolve("export-prod/src/main/resources/application-prod.properties")).content()
                .contains("camel.main.devConsoleEnabled");
    }

    private ExportRequest profileRequest(Path src, String profile) {
        ExportRequest request = new ExportRequest();
        request.files.add(src.toString());
        request.profile = profile;
        request.runtime = RuntimeType.main;
        request.exportDir = dir.resolve("export-" + (profile != null ? profile : "none")).toString();
        request.workDir = dir.resolve("work-" + (profile != null ? profile : "none"));
        request.mavenWrapper = false;
        request.quiet = true;
        return request;
    }

    private ExportRequest request() {
        ExportRequest request = new ExportRequest();
        request.files.add(route.toString());
        request.runtime = RuntimeType.main;
        request.exportDir = dir.resolve("export").toString();
        request.workDir = dir.resolve("work");
        request.mavenWrapper = false;
        request.quiet = true;
        return request;
    }
}
