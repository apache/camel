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

import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.main.KameletMain;
import org.apache.camel.main.Main;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RunPipelineTest {

    @TempDir
    Path dir;

    private RunRequest request() {
        RunRequest request = new RunRequest();
        request.workDir = dir.resolve("work");
        request.files.add("route.camel.yaml");
        return request;
    }

    /**
     * CAMEL-28577: camel run --dev without files, the routes named in application.properties: those files are watched
     * as the files given to the run, else saving a route did nothing.
     */
    @Test
    void devRunWithoutFilesWatchesTheRoutesOfTheApplicationProperties() throws Exception {
        Path route = Files.writeString(dir.resolve("sample2.camel.yaml"), "- from:\n    uri: timer:x\n");
        RunRequest request = new RunRequest();
        request.workDir = dir.resolve("work");
        request.baseDir = dir;
        request.dev = true;
        Properties profile = new Properties();
        profile.setProperty("camel.main.routesIncludePattern", "file:" + route.toAbsolutePath());
        KameletMain main = new KameletMain("jbang");

        assertThat(new RunPipeline(request).configure(main, profile)).isZero();

        Properties initial = main.getInitialProperties();
        assertThat(initial.getProperty("camel.main.routesReloadEnabled")).isEqualTo("true");
        assertThat(Path.of(initial.getProperty("camel.main.routesReloadDirectory")).toAbsolutePath().normalize())
                .isEqualTo(dir.toAbsolutePath().normalize());
        assertThat(initial.getProperty("camel.main.routesReloadPattern")).isEqualTo("sample2.camel.yaml");
    }

    /**
     * CAMEL-29015: the folders that are left out do not replace the excludes of application.properties.
     */
    @Test
    void theExcludesOfTheApplicationPropertiesAreKept() throws Exception {
        RunRequest request = new RunRequest();
        request.workDir = dir.resolve("work");
        request.sourceDir = Files.createDirectories(dir.resolve("app")).toString();
        request.excludes = List.of("old/**");
        Properties profile = new Properties();
        profile.setProperty("camel.main.routesExcludePattern", "file:**/draft.yaml");
        KameletMain main = new KameletMain("jbang");

        assertThat(new RunPipeline(request).configure(main, profile)).isZero();

        String base = "file:" + request.sourceDir.replace('\\', '/');
        // the application properties win over an initial property, so the pattern is an override property
        assertThat(main.getOverrideProperties().getProperty("camel.main.routesExcludePattern"))
                .isEqualTo("file:**/draft.yaml," + base + "/old/**," + base + "/**/target/**," + base + "/test/**");
    }

    /**
     * CAMEL-28925: with --observe, a GenAI component that a route uses and that is downloaded then (not a declared
     * dependency) brings camel-ai-observability: KameletMain is told so.
     */
    @Test
    void observeAsksForGenAiObservabilityOfTheComponentsDownloadedAtRuntime() throws Exception {
        assertThat(aiObservability(true, false, null)).isEqualTo("true");
        assertThat(aiObservability(false, false, "true")).isEqualTo("true");
        // turned off in the application properties, not asked, or the silent run of camel export
        assertThat(aiObservability(true, false, "false")).isNull();
        assertThat(aiObservability(false, false, null)).isNull();
        assertThat(aiObservability(true, true, null)).isNull();
    }

    private String aiObservability(boolean observe, boolean exportRun, String enabled) throws Exception {
        Path route = Files.writeString(dir.resolve("ai.camel.yaml"), "- from:\n    uri: timer:x\n");
        RunRequest request = new RunRequest();
        request.workDir = dir.resolve("work");
        request.baseDir = dir;
        request.files.add(route.toString());
        request.observe = observe;
        request.exportRun = exportRun;
        Properties profile = new Properties();
        if (enabled != null) {
            profile.setProperty("camel.aiObservability.enabled", enabled);
        }
        KameletMain main = new KameletMain(RunPipeline.CAMEL_INSTANCE_TYPE);

        assertThat(new RunPipeline(request).configure(main, profile)).isZero();

        return main.getInitialProperties().getProperty("camel.jbang.aiObservability");
    }

    @Test
    void theLocalRouteFilesOfTheRoutesIncludePattern() {
        Properties profile = new Properties();
        profile.setProperty("camel.main.routesIncludePattern",
                "file:sample2.camel.yaml, routes/b.xml,classpath:camel/c.yaml,"
                                                               + "github:apache:camel-kamelets-examples:main:x.yaml,"
                                                               + "file:routes/*.yaml,file:dir/**?optional=true");

        // the files without a scheme or of file:, but no wildcard pattern, nor a route of the classpath or GitHub
        assertThat(RunPipeline.routesIncludePatternFiles(profile)).containsExactly("sample2.camel.yaml", "routes/b.xml");
        assertThat(RunPipeline.routesIncludePatternFiles(new Properties())).isEmpty();
        assertThat(RunPipeline.routesIncludePatternFiles(null)).isEmpty();
    }

    @Test
    void anOptionGivenOnTheCommandLineWinsOverTheApplicationProperties() {
        // with camel.main.tracing=false in the file, --trace printed nothing (CAMEL-26930)
        RunRequest request = request();
        request.givenOptions.add("trace");
        request.givenOptions.add("console");
        KameletMain main = new KameletMain("jbang");
        Properties profile = new Properties();
        profile.setProperty("camel.main.tracing", "false");
        profile.setProperty("camel.jbang.console", "false");
        RunPipeline pipeline = new RunPipeline(request);

        pipeline.writeOption(main, profile, "trace", "camel.main.tracing", "true");
        pipeline.writeOption(main, profile, "console", "camel.jbang.console", "true");

        // camel-main binds the override, KameletMain reads the initial property
        assertThat(main.getOverrideProperties().getProperty("camel.main.tracing")).isEqualTo("true");
        assertThat(main.getInitialProperties().getProperty("camel.main.tracing")).isEqualTo("true");
        assertThat(main.getOverrideProperties().getProperty("camel.jbang.console")).isEqualTo("true");
        assertThat(main.getInitialProperties().getProperty("camel.jbang.console")).isEqualTo("true");
    }

    @Test
    void theApplicationPropertiesAreTheDefaultOfAnOptionNotGiven() {
        RunRequest request = request();
        KameletMain main = new KameletMain("jbang");
        Properties profile = new Properties();
        profile.setProperty("camel.jbang.health", "true");
        RunPipeline pipeline = new RunPipeline(request);

        pipeline.writeOption(main, profile, "health", "camel.jbang.health", "false");
        pipeline.writeOption(main, profile, "metrics", "camel.jbang.metrics", "false");

        assertThat(main.getInitialProperties().getProperty("camel.jbang.health")).isEqualTo("true");
        // no override: none was given
        assertThat(main.getOverrideProperties()).isNull();
        // neither given nor in the file: the default of the option, as before
        assertThat(main.getInitialProperties().getProperty("camel.jbang.metrics")).isEqualTo("false");
    }

    @Test
    void theVersionsGivenOnTheCommandLineWinOverTheApplicationProperties() {
        RunRequest request = request();
        request.camelVersion = "4.23.0";
        request.javaVersion = "25";
        request.stub = "jms";
        request.givenOptions.add("camel-version");
        request.givenOptions.add("stub");
        Properties profile = new Properties();
        profile.setProperty("camel.jbang.camel-version", "4.18.0");
        profile.setProperty("camel.jbang.javaVersion", "21");
        profile.setProperty("camel.jbang.stub", "kafka");

        RunProfileProperties.applyTo(request, profile);

        assertThat(request.camelVersion).isEqualTo("4.23.0");
        assertThat(request.stub).isEqualTo("jms");
        // not given: the file
        assertThat(request.javaVersion).isEqualTo("21");
    }

    @Test
    void shouldAlignManagementPortWithAppPortForOpenApiUi() {
        RunRequest request = request();
        request.openapiUi = true;
        request.port = 9090;

        new RunPipeline(request).prepareOpenApiUiServerOptions();

        assertThat(request.port).isEqualTo(9090);
        assertThat(request.managementPort).isEqualTo(9090);
    }

    @Test
    void shouldPreserveExplicitManagementPortForOpenApiUi() {
        RunRequest request = request();
        request.openapiUi = true;
        request.port = 9090;
        request.managementPort = 9999;

        new RunPipeline(request).prepareOpenApiUiServerOptions();

        assertThat(request.port).isEqualTo(9090);
        assertThat(request.managementPort).isEqualTo(9999);
    }

    @Test
    void shouldApplyOpenApiUiOverrideProperties() {
        RunRequest request = request();
        request.openapiUi = true;
        Main main = new Main();

        new RunPipeline(request).applyOpenApiUiRuntimeOptions(main);

        assertThat(main.getOverrideProperties().getProperty("camel.rest.component")).isEqualTo("platform-http");
        assertThat(main.getOverrideProperties().getProperty("camel.rest.apiContextPath")).isEqualTo("/q/openapi.json");
        assertThat(main.getOverrideProperties().getProperty("camel.management.openapiUiEnabled")).isEqualTo("true");
        assertThat(main.getOverrideProperties().getProperty("camel.server.enabled")).isEqualTo("true");
        assertThat(main.getOverrideProperties().getProperty("camel.management.enabled")).isEqualTo("true");
    }

    @Test
    void debuggingWithTheSanitizerTurnsOffItsStillPendingWarning() {
        // camel debug runs camel run with --prop=camel.debug.enabled=true: a breakpoint holds the calls of the steps
        // around it, which are not callbacks still pending
        RunRequest request = request();
        request.sanitizer = true;
        request.applicationProperties = new String[] { "camel.debug.enabled=true" };
        KameletMain main = new KameletMain("jbang");

        new RunPipeline(request).applySanitizerRuntimeOptions(main, null);

        // an initial property, which the application properties and the command line override
        assertThat(main.getInitialProperties().getProperty("camel.sanitizer.pendingTimeout")).isEqualTo("0");
    }

    @Test
    void debuggingWithTheSanitizerKeepsAPendingTimeoutThatIsSet() {
        RunRequest request = request();
        request.sanitizer = true;
        request.applicationProperties
                = new String[] { "camel.debug.enabled=true", "camel.sanitizer.pendingTimeout=5m" };
        KameletMain main = new KameletMain("jbang");
        new RunPipeline(request).applySanitizerRuntimeOptions(main, null);
        assertThat(main.getInitialProperties().getProperty("camel.sanitizer.pendingTimeout")).isNull();

        request.applicationProperties = null;
        Properties profile = new Properties();
        profile.setProperty("camel.debug.enabled", "true");
        profile.setProperty("camel.sanitizer.pendingTimeout", "5m");
        main = new KameletMain("jbang");
        new RunPipeline(request).applySanitizerRuntimeOptions(main, profile);
        assertThat(main.getInitialProperties().getProperty("camel.sanitizer.pendingTimeout")).isNull();
    }

    @Test
    void runningWithTheSanitizerKeepsItsStillPendingWarning() {
        RunRequest request = request();
        request.sanitizer = true;
        KameletMain main = new KameletMain("jbang");

        new RunPipeline(request).applySanitizerRuntimeOptions(main, new Properties());

        assertThat(main.getInitialProperties().getProperty("camel.sanitizer.pendingTimeout")).isNull();
    }

    @Test
    void applyMcpStdioOverridesProfileHttpTransport() {
        RunRequest request = request();
        request.mcpStdio = true;
        request.mcpTags = "agent";
        KameletMain main = new KameletMain("jbang");
        Properties profile = new Properties();
        profile.setProperty("camel.server.mcp-transport", "http");
        profile.setProperty("camel.server.mcp-enabled", "false");

        new RunPipeline(request).applyMcpStdioRuntimeOptions(main, profile);

        assertThat(main.getOverrideProperties().getProperty("camel.server.mcp-transport")).isEqualTo("stdio");
        assertThat(main.getOverrideProperties().getProperty("camel.server.mcp-enabled")).isEqualTo("true");
        assertThat(main.getOverrideProperties().getProperty("camel.server.mcp-tags")).isEqualTo("agent");
        assertThat(main.getOverrideProperties().getProperty("camel.main.startupSummaryLevel")).isEqualTo("Off");
    }

    @Test
    void mcpStdioIsExclusiveFromDevMcpFlag() {
        RunRequest request = request();
        request.mcpStdio = true;
        request.mcp = true;
        KameletMain main = new KameletMain("jbang");

        assertThatThrownBy(() -> new RunPipeline(request).applyMcpStdioRuntimeOptions(main, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--mcp-stdio and --mcp cannot be used together");
    }

    @Test
    void mcpStdioIsExclusiveFromProfileDevMcpFlag() {
        RunRequest request = request();
        request.mcpStdio = true;
        KameletMain main = new KameletMain("jbang");
        Properties profile = new Properties();
        profile.setProperty("camel.jbang.mcp", "true");

        assertThatThrownBy(() -> new RunPipeline(request).applyMcpStdioRuntimeOptions(main, profile))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--mcp-stdio and --mcp cannot be used together");
    }

    @Test
    void applyMcpTagsOverrideForHttpAiToolServer() {
        RunRequest request = request();
        request.mcpTags = "crm,notify";
        KameletMain main = new KameletMain("jbang");
        Properties profile = new Properties();
        profile.setProperty("camel.server.mcp-enabled", "true");
        RunPipeline pipeline = new RunPipeline(request);

        assertThat(pipeline.isAiToolMcpServerEnabled(profile)).isTrue();
        pipeline.applyMcpTagsOverride(main);

        assertThat(main.getOverrideProperties().getProperty("camel.server.mcp-tags")).isEqualTo("crm,notify");
    }

    @Test
    void mcpEnabledFromTheCommandLineAppliesTheMcpTags() {
        // camel run --prop camel.server.mcp-enabled=true --mcp-tags=crm (CAMEL-27404)
        RunRequest request = request();
        request.applicationProperties = new String[] { "camel.server.mcp-enabled=true" };
        request.mcpTags = "crm";
        KameletMain main = new KameletMain("jbang");
        RunPipeline pipeline = new RunPipeline(request);

        assertThat(pipeline.isAiToolMcpServerEnabled(new Properties())).isTrue();
        assertThat(pipeline.isAiToolMcpServerEnabled(null)).isTrue();
        pipeline.applyMcpTagsOverride(main);
        assertThat(main.getOverrideProperties().getProperty("camel.server.mcp-tags")).isEqualTo("crm");

        request.applicationProperties = new String[] { "camel.server.mcpEnabled = true" };
        assertThat(pipeline.isAiToolMcpServerEnabled(null)).isTrue();
    }

    @Test
    void mcpEnabledFromAJvmSystemProperty() {
        RunRequest request = request();
        RunPipeline pipeline = new RunPipeline(request);
        assertThat(pipeline.isAiToolMcpServerEnabled(null)).isFalse();

        System.setProperty("camel.server.mcp-enabled", "true");
        try {
            assertThat(pipeline.isAiToolMcpServerEnabled(null)).isTrue();
        } finally {
            System.clearProperty("camel.server.mcp-enabled");
        }
    }

    @Test
    void theCommandLineWinsOverTheProfileForMcpEnabled() {
        RunRequest request = request();
        request.applicationProperties = new String[] { "camel.server.mcp-enabled=false" };
        Properties profile = new Properties();
        profile.setProperty("camel.server.mcp-enabled", "true");

        assertThat(new RunPipeline(request).isAiToolMcpServerEnabled(profile)).isFalse();
    }

    @Test
    void mcpStdioFromTheCommandLine() {
        RunRequest request = request();
        request.applicationProperties = new String[] { "camel.server.mcp-transport=stdio" };

        assertThat(RunPipeline.isMcpStdioEnabled(request, null)).isTrue();

        request.applicationProperties = null;
        assertThat(RunPipeline.isMcpStdioEnabled(request, null)).isFalse();
        System.setProperty("camel.server.mcp-transport", "stdio");
        try {
            assertThat(RunPipeline.isMcpStdioEnabled(request, null)).isTrue();
        } finally {
            System.clearProperty("camel.server.mcp-transport");
        }
    }

    @Test
    void applyMcpTagsOverrideForStdioOfTheProfile() {
        RunRequest request = request();
        request.mcpTags = "agent";
        KameletMain main = new KameletMain("jbang");
        Properties profile = new Properties();
        profile.setProperty("camel.server.mcp-transport", "stdio");

        new RunPipeline(request).applyMcpStdioRuntimeOptions(main, profile);

        assertThat(main.getOverrideProperties().getProperty("camel.server.mcp-tags")).isEqualTo("agent");
    }

    @Test
    void mcpStdioOfTheProfile() {
        Properties profile = new Properties();
        profile.setProperty("camel.server.mcp-transport", " STDIO ");

        assertThat(RunPipeline.isMcpStdioEnabled(false, profile)).isTrue();
        assertThat(RunPipeline.isMcpStdioEnabled(true, null)).isTrue();
        assertThat(RunPipeline.isMcpStdioEnabled(false, null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "/" })
    void anAbsoluteDirectoryIsRunAsTheSourceDirectory(String trailing) throws Exception {
        // on Windows it was no directory, as C: was taken for a scheme (CAMEL-28392)
        Path routes = Files.createDirectories(dir.resolve("routes"));
        RunRequest request = request();
        request.files.set(0, routes + trailing);

        assertThat(RunPipeline.detectDirectory(request)).isEqualTo(routes);
        assertThat(request.sourceDir).isEqualTo(routes.toString());
        assertThat(request.files).isEmpty();
    }

    @Test
    void theSourceDirectoryIsGivenWithTheFilePrefix() throws Exception {
        // on Windows the run failed, as the prefix was part of the path (CAMEL-28411)
        Path routes = Files.createDirectories(dir.resolve("routes"));
        RunRequest request = request();
        request.files.clear();
        request.sourceDir = "file:" + routes;

        assertThat(RunPipeline.detectDirectory(request)).isNull();
        assertThat(request.sourceDir).isEqualTo(routes.toString());
    }

    @Test
    void anAbsoluteDirectoryOfAMavenProjectRunsItsFiles() throws Exception {
        Path project = Files.createDirectories(dir.resolve("project"));
        Path pom = Files.writeString(project.resolve("pom.xml"), "<project/>");
        RunRequest request = request();
        request.files.set(0, project.toString());

        assertThat(RunPipeline.detectDirectory(request)).isEqualTo(project);
        assertThat(request.sourceDir).isNull();
        assertThat(request.files).map(Path::of).containsExactly(pom);
    }

    @ParameterizedTest
    @EnumSource(value = RuntimeType.class, names = { "springBoot", "quarkus" })
    void anEmptyDirectoryDoesNotRunWithAnExportedRuntime(RuntimeType runtime) throws Exception {
        // with no files, the run exported and ran the settings and routes of the previous integration (CAMEL-28409)
        Path empty = Files.createDirectories(dir.resolve("empty"));
        RunRequest request = request();
        request.runtime = runtime;
        request.files.set(0, empty + "/");

        assertThatThrownBy(() -> RunPipeline.detectDirectory(request))
                .isInstanceOf(FileNotFoundException.class)
                .hasMessage("No files found in directory: " + empty);
    }

    @ParameterizedTest
    @EnumSource(value = RuntimeType.class, names = { "springBoot", "quarkus" })
    void aDirectoryOfOnlyHiddenFilesDoesNotRunWithAnExportedRuntime(RuntimeType runtime) throws Exception {
        // the files of a directory are its files that are not hidden, as in an export (CAMEL-28409)
        Path hidden = Files.createDirectories(dir.resolve("hidden"));
        Files.writeString(hidden.resolve(".route.camel.yaml"), "- route:");
        RunRequest request = request();
        request.runtime = runtime;
        request.files.set(0, hidden.toString());

        assertThatThrownBy(() -> RunPipeline.detectDirectory(request))
                .isInstanceOf(FileNotFoundException.class)
                .hasMessage("No files found in directory: " + hidden);
    }

    @ParameterizedTest
    @EnumSource(value = RuntimeType.class, names = { "springBoot", "quarkus" })
    void aDirectoryWithFilesRunsItsFilesWithAnExportedRuntime(RuntimeType runtime) throws Exception {
        Path routes = Files.createDirectories(dir.resolve("routes"));
        Path route = Files.writeString(routes.resolve("route.camel.yaml"), "- route:");
        RunRequest request = request();
        request.runtime = runtime;
        request.files.set(0, routes.toString());

        assertThat(RunPipeline.detectDirectory(request)).isEqualTo(routes);
        assertThat(request.sourceDir).isNull();
        assertThat(request.files).map(Path::of).containsExactly(route);
    }
}
