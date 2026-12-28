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
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.util.FileUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link Exporter#copySourceFiles} focusing on the multi-directory {@code --local-kamelet-dir} handling
 * (CAMEL-26371), a directory given as {@code --local-kamelet-dir} whose name has a dot (CAMEL-28288, CAMEL-28290), and
 * the JKube fragments (CAMEL-26409), and the application.properties of the project (CAMEL-28407).
 *
 * <p>
 * Each test constructs a minimal settings file and calls {@code copySourceFiles} directly, bypassing the full Maven
 * export pipeline so the tests run fast and without network access.
 */
class ExporterCopySourceFilesTest {

    /** Thin subclass that exposes {@code copySourceFiles} for testing. */
    private static class TestableExport extends CamelMainExporter {
        TestableExport() {
            this(false);
        }

        TestableExport(boolean symbolicLink) {
            this(symbolicLink, new ExportContext());
        }

        TestableExport(boolean symbolicLink, ExportContext context) {
            super(request(symbolicLink), context);
        }

        private static ExportRequest request(boolean symbolicLink) {
            // copySourceFiles calls mavenResolver.repos() and the plugins; skip the plugins
            // so the tests don't need a plugin infrastructure.
            ExportRequest request = new ExportRequest();
            request.skipPlugins = true;
            request.symbolicLink = symbolicLink;
            return request;
        }

        void runCopySourceFiles(
                Path settings, Path profile, Path srcJavaDirRoot, Path srcJavaDir,
                Path srcResourcesDir, Path srcCamelResourcesDir, Path srcKameletsResourcesDir)
                throws Exception {
            copySourceFiles(settings, profile, srcJavaDirRoot, srcJavaDir,
                    srcResourcesDir, srcCamelResourcesDir, srcKameletsResourcesDir, null);
        }

        void runCopySettingsAndProfile(Path settings, Path profile, Path targetDir) throws Exception {
            copySettingsAndProfile(settings, profile, targetDir, null);
        }
    }

    private Path tempDir;

    @BeforeEach
    void setup() throws IOException {
        tempDir = Files.createTempDirectory("camel-export-copy-test");
    }

    @AfterEach
    void tearDown() {
        FileUtil.removeDir(tempDir.toFile());
    }

    /**
     * Regression test for CAMEL-26371: when two directories are given in LOCAL_KAMELET_DIR (each prefixed with "file:"
     * as written by Run.createMainInstance), the kamelet that lives in the second directory must be copied to the
     * kamelets resource directory.
     */
    @Test
    void shouldCopyKameletFromSecondLocalKameletDir() throws Exception {
        // Two local-kamelet directories: the kamelet lives only in the second one
        Path dir1 = Files.createTempDirectory(tempDir, "dir1");
        Path dir2 = Files.createTempDirectory(tempDir, "dir2");

        // Place the kamelet file in dir2 only
        String kameletName = "my-source";
        Path kameletFile = dir2.resolve(kameletName + ".kamelet.yaml");
        Files.writeString(kameletFile,
                "apiVersion: camel.apache.org/v1\nkind: Kamelet\nmetadata:\n  name: " + kameletName + "\n");

        // Build a settings file that mirrors what Run.createMainInstance() writes:
        // LOCAL_KAMELET_DIR = "file:<dir1>,file:<dir2>" and "kamelet=<name>"
        Path settings = tempDir.resolve(".camel-jbang-run.properties");
        String localKameletDirValue = "file:" + propertyPath(dir1) + ",file:" + propertyPath(dir2);
        Files.writeString(settings,
                "camel.jbang.localKameletDir=" + localKameletDirValue + "\n"
                                    + "kamelet=" + kameletName + "\n");

        // Create the output directory tree
        Path srcRoot = Files.createDirectories(tempDir.resolve("src/main/java"));
        Path srcResources = Files.createDirectories(tempDir.resolve("src/main/resources"));
        Path srcCamel = Files.createDirectories(srcResources.resolve("camel"));
        Path srcKamelets = Files.createDirectories(srcResources.resolve("kamelets"));

        // A profile file is required by copySourceFiles (to skip copying it); use a dummy path
        Path profile = tempDir.resolve("application.properties");
        Files.writeString(profile, "");

        TestableExport cmd = new TestableExport();
        cmd.runCopySourceFiles(settings, profile, srcRoot, srcRoot, srcResources, srcCamel, srcKamelets);

        // The kamelet file must have been copied into the kamelets resource directory
        assertThat(srcKamelets.resolve(kameletName + ".kamelet.yaml"))
                .as("kamelet from second dir should be copied to kamelets resource directory")
                .isRegularFile();
    }

    /**
     * CAMEL-26409: a JKube fragment given with a path is exported by its file name into src/main/jkube, where JKube
     * reads the fragments (a subdirectory there is an environment of JKube).
     */
    @Test
    void shouldExportJKubeFragmentGivenWithPathByItsFileName() throws Exception {
        Path k8s = Files.createDirectories(tempDir.resolve("k8s"));
        Path fragment = k8s.resolve("deployment.jkube.yaml");
        Files.writeString(fragment, "spec:\n  replicas: 2\n");

        Path settings = tempDir.resolve(".camel-jbang-run.properties");
        Files.writeString(settings, "camel.jbang.jkubeFiles=" + propertyPath(fragment) + "\n");

        Path srcRoot = Files.createDirectories(tempDir.resolve("src/main/java"));
        Path srcResources = Files.createDirectories(tempDir.resolve("src/main/resources"));
        Path srcCamel = Files.createDirectories(srcResources.resolve("camel"));
        Path srcKamelets = Files.createDirectories(srcResources.resolve("kamelets"));
        Path profile = tempDir.resolve("application.properties");
        Files.writeString(profile, "");

        new TestableExport().runCopySourceFiles(settings, profile, srcRoot, srcRoot, srcResources, srcCamel, srcKamelets);

        Path jkube = tempDir.resolve("src/main/jkube");
        assertThat(jkube.resolve("deployment.yaml")).hasContent("spec:\n  replicas: 2");
        try (var files = Files.list(jkube)) {
            assertThat(files).containsExactly(jkube.resolve("deployment.yaml"));
        }
    }

    /**
     * Sanity check: a single directory (no comma) still works correctly.
     */
    @Test
    void shouldCopyKameletFromSingleLocalKameletDir() throws Exception {
        Path dir1 = Files.createTempDirectory(tempDir, "dir1");

        String kameletName = "my-sink";
        Path kameletFile = dir1.resolve(kameletName + ".kamelet.yaml");
        Files.writeString(kameletFile,
                "apiVersion: camel.apache.org/v1\nkind: Kamelet\nmetadata:\n  name: " + kameletName + "\n");

        Path settings = tempDir.resolve(".camel-jbang-run.properties");
        Files.writeString(settings,
                "camel.jbang.localKameletDir=file:" + propertyPath(dir1) + "\n"
                                    + "kamelet=" + kameletName + "\n");

        Path srcRoot = Files.createDirectories(tempDir.resolve("src/main/java"));
        Path srcResources = Files.createDirectories(tempDir.resolve("src/main/resources"));
        Path srcCamel = Files.createDirectories(srcResources.resolve("camel"));
        Path srcKamelets = Files.createDirectories(srcResources.resolve("kamelets"));
        Path profile = tempDir.resolve("application.properties");
        Files.writeString(profile, "");

        TestableExport cmd = new TestableExport();
        cmd.runCopySourceFiles(settings, profile, srcRoot, srcRoot, srcResources, srcCamel, srcKamelets);

        assertThat(srcKamelets.resolve(kameletName + ".kamelet.yaml"))
                .as("kamelet from single dir should be copied to kamelets resource directory")
                .isRegularFile();
    }

    /**
     * A directory whose name has a dot is a directory to search the Kamelets in, as one without a dot: in dev mode the
     * Kamelet that the routes use becomes a symbolic link to its source, and the kamelets directory stays a directory
     * (CAMEL-28288). The other files of the directory are not exported.
     */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void shouldLinkKameletOfDottedLocalKameletDirInDevMode() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("sources/demo-1.0"));
        Files.writeString(dir.resolve("hello.camel.yaml"), "- from:\n    uri: timer:tick\n");
        Path kamelet = dir.resolve("my-source.kamelet.yaml");
        Files.writeString(kamelet, "apiVersion: camel.apache.org/v1\nkind: Kamelet\n");

        Path settings = writeLocalKameletDirSettings(List.of(dir), "my-source");
        Path build = tempDir.resolve("build");
        Path export = tempDir.resolve("export");
        TestableExport cmd = new TestableExport(true);
        runCopySourceFiles(cmd, settings, build);
        PathUtils.copyDirectory(build, export);
        cmd.createDeferredSymlinks(build, export);

        Path kamelets = export.resolve("src/main/resources/kamelets");
        assertThat(kamelets).isDirectory();
        assertThat(Files.isSymbolicLink(kamelets)).isFalse();
        Path link = kamelets.resolve("my-source.kamelet.yaml");
        assertThat(Files.isSymbolicLink(link)).as("%s should be a symbolic link", link).isTrue();
        assertThat(Files.readSymbolicLink(link)).isEqualTo(kamelet.toAbsolutePath());
        assertThat(kamelets.resolve("hello.camel.yaml")).doesNotExist();
    }

    /**
     * The Kamelets that the routes use are exported each from the directory that has it, when the directories have a
     * dot in their names.
     */
    @Test
    void shouldExportKameletsOfTwoDottedLocalKameletDirs() throws Exception {
        Path dir1 = Files.createDirectories(tempDir.resolve("sources/a-1.0"));
        Files.writeString(dir1.resolve("x.kamelet.yaml"), "from a-1.0");
        Path dir2 = Files.createDirectories(tempDir.resolve("sources/b-2.0"));
        Files.writeString(dir2.resolve("y.kamelet.yaml"), "from b-2.0");

        Path build = tempDir.resolve("build");
        runCopySourceFiles(new TestableExport(), writeLocalKameletDirSettings(List.of(dir1, dir2), "x", "y"), build);

        Path kamelets = build.resolve("src/main/resources/kamelets");
        assertThat(kamelets.resolve("x.kamelet.yaml")).hasContent("from a-1.0");
        assertThat(kamelets.resolve("y.kamelet.yaml")).hasContent("from b-2.0");
    }

    /**
     * CAMEL-28290: a Kamelet in two directories is exported from the first one, as it is resolved from there, when the
     * later directory has a dot in its name: it used to be exported from both, and the export failed.
     */
    @Test
    void shouldExportShadowedKameletFromFirstLocalKameletDir() throws Exception {
        Path overrides = Files.createDirectories(tempDir.resolve("sources/overrides"));
        Files.writeString(overrides.resolve("x.kamelet.yaml"), "from overrides");
        Path base = Files.createDirectories(tempDir.resolve("sources/base-1.0"));
        Files.writeString(base.resolve("x.kamelet.yaml"), "from base-1.0");

        Path build = tempDir.resolve("build");
        runCopySourceFiles(new TestableExport(), writeLocalKameletDirSettings(List.of(overrides, base), "x"), build);

        Path kamelets = build.resolve("src/main/resources/kamelets");
        assertThat(kamelets.resolve("x.kamelet.yaml")).hasContent("from overrides");
    }

    /**
     * A directory whose name has a dot exports only the Kamelets that the routes use, as one without a dot: not its
     * other Kamelets, nor its other files.
     */
    @Test
    void shouldNotExportUnusedFilesOfDottedLocalKameletDir() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("sources/demo-1.0"));
        Files.writeString(dir.resolve("used.kamelet.yaml"), "apiVersion: camel.apache.org/v1\nkind: Kamelet\n");
        Files.writeString(dir.resolve("unused.kamelet.yaml"), "apiVersion: camel.apache.org/v1\nkind: Kamelet\n");
        Files.writeString(dir.resolve("README.md"), "# Kamelets\n");

        Path build = tempDir.resolve("build");
        runCopySourceFiles(new TestableExport(), writeLocalKameletDirSettings(List.of(dir), "used"), build);

        Path kamelets = build.resolve("src/main/resources/kamelets");
        try (Stream<Path> files = Files.list(kamelets)) {
            assertThat(files).containsExactly(kamelets.resolve("used.kamelet.yaml"));
        }
    }

    /**
     * Where symbolic links cannot be created, such as on Windows without the privilege for it, the files of the project
     * stay copies of the sources, and the user is told once (CAMEL-28391).
     */
    @Test
    void shouldKeepTheCopiesWhenSymbolicLinksCannotBeCreatedInDevMode() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("sources/demo-1.0"));
        Files.writeString(dir.resolve("a.kamelet.yaml"), "from a");
        Files.writeString(dir.resolve("b.kamelet.yaml"), "from b");

        Path build = tempDir.resolve("build");
        Path export = tempDir.resolve("export");
        StringPrinter printer = new StringPrinter();
        TestableExport cmd = new TestableExport(true, new ExportContext().withPrinter(printer)) {
            @Override
            void createSymbolicLink(Path link, Path source) throws IOException {
                throw new FileSystemException(link.toString(), null, "A required privilege is not held by the client");
            }
        };
        // as camel run exports
        cmd.request.quiet = true;
        runCopySourceFiles(cmd, writeLocalKameletDirSettings(List.of(dir), "a", "b"), build);
        PathUtils.copyDirectory(build, export);
        cmd.createDeferredSymlinks(build, export);

        Path kamelets = export.resolve("src/main/resources/kamelets");
        Path a = kamelets.resolve("a.kamelet.yaml");
        Path b = kamelets.resolve("b.kamelet.yaml");
        try (var files = Files.list(kamelets)) {
            assertThat(files).containsExactlyInAnyOrder(a, b);
        }
        assertThat(a).hasSameTextualContentAs(dir.resolve("a.kamelet.yaml"));
        assertThat(b).hasSameTextualContentAs(dir.resolve("b.kamelet.yaml"));
        assertThat(printer.getOutput()).containsOnlyOnce("WARN: Cannot create symbolic links")
                .contains("A required privilege is not held by the client");
    }

    /**
     * A link that an export left behind when it was stopped does not make the next one keep the copies.
     */
    @Test
    void shouldReplaceALeftoverLinkInDevMode() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("sources/demo-1.0"));
        Files.writeString(dir.resolve("a.kamelet.yaml"), "from a");

        Path build = tempDir.resolve("build");
        Path export = tempDir.resolve("export");
        StringPrinter printer = new StringPrinter();
        TestableExport cmd = new TestableExport(true, new ExportContext().withPrinter(printer)) {
            @Override
            void createSymbolicLink(Path link, Path source) throws IOException {
                // a file instead of a link, as Windows may not allow links: it also fails when the link exists
                Files.writeString(link, "link to " + source.getFileName(), StandardOpenOption.CREATE_NEW);
            }
        };
        runCopySourceFiles(cmd, writeLocalKameletDirSettings(List.of(dir), "a"), build);
        PathUtils.copyDirectory(build, export);
        Path kamelets = export.resolve("src/main/resources/kamelets");
        Files.writeString(kamelets.resolve(".a.kamelet.yaml.link"), "leftover");
        cmd.createDeferredSymlinks(build, export);

        Path a = kamelets.resolve("a.kamelet.yaml");
        try (var files = Files.list(kamelets)) {
            assertThat(files).containsExactly(a);
        }
        assertThat(a).hasContent("link to a.kamelet.yaml");
        assertThat(printer.getOutput()).doesNotContain("Cannot create symbolic links");
    }

    /**
     * CAMEL-28290: the local Kamelet directories also start {@code camel.component.kamelet.location}, written to the
     * settings with a Kamelet file given to run. They are not copied from there either, so a shadowed Kamelet is still
     * exported from the first directory that has it.
     */
    @Test
    void shouldExportShadowedKameletFromFirstLocalKameletDirNextToKameletFile() throws Exception {
        Path overrides = Files.createDirectories(tempDir.resolve("sources/overrides"));
        Files.writeString(overrides.resolve("x.kamelet.yaml"), "from overrides");
        Path base = Files.createDirectories(tempDir.resolve("sources/base-1.0"));
        Files.writeString(base.resolve("x.kamelet.yaml"), "from base-1.0");
        Files.writeString(base.resolve("unused.kamelet.yaml"), "unused");
        Path my = Files.writeString(tempDir.resolve("sources/my.kamelet.yaml"), "my kamelet");

        Path settings = writeLocalKameletDirSettings(List.of(overrides, base), "x");
        Files.writeString(settings, "camel.component.kamelet.location=file:" + propertyPath(overrides) + ",file:"
                                    + propertyPath(base) + ",classpath:kamelets,file:" + propertyPath(my) + "\n",
                StandardOpenOption.APPEND);

        Path build = tempDir.resolve("build");
        runCopySourceFiles(new TestableExport(), settings, build);

        Path kamelets = build.resolve("src/main/resources/kamelets");
        try (Stream<Path> files = Files.list(kamelets)) {
            assertThat(files).containsExactlyInAnyOrder(kamelets.resolve("my.kamelet.yaml"),
                    kamelets.resolve("x.kamelet.yaml"));
        }
        assertThat(kamelets.resolve("x.kamelet.yaml")).hasContent("from overrides");
        assertThat(kamelets.resolve("my.kamelet.yaml")).hasContent("my kamelet");
    }

    /**
     * CAMEL-28407: camel run gives the profile as a path (./application.properties, or demo/application.properties for
     * a directory), which is not copied as a source file, as the export writes the application.properties of the
     * project from it.
     */
    @Test
    void shouldNotCopyProfileGivenWithPath() throws Exception {
        Path profile = tempDir.resolve("application.properties");
        Files.writeString(profile, "greeting=hey\n");
        Path route = tempDir.resolve("hello.camel.yaml");
        Files.writeString(route, "- from:\n    uri: timer:tick\n");
        Path settings = tempDir.resolve(".camel-jbang-run.properties");
        Files.writeString(settings,
                "camel.main.routesIncludePattern=file:" + propertyPath(route) + "\n"
                                    + "camel.component.properties.location=file:" + propertyPath(tempDir) + "/./sub/../"
                                    + "application.properties\n");
        Files.createDirectories(tempDir.resolve("sub"));

        Path build = tempDir.resolve("build");
        Path srcRoot = Files.createDirectories(build.resolve("src/main/java"));
        Path srcResources = Files.createDirectories(build.resolve("src/main/resources"));
        Path srcCamel = Files.createDirectories(srcResources.resolve("camel"));
        Path srcKamelets = Files.createDirectories(srcResources.resolve("kamelets"));
        new TestableExport().runCopySourceFiles(settings, profile, srcRoot, srcRoot, srcResources, srcCamel, srcKamelets);

        assertThat(srcResources.resolve("application.properties")).doesNotExist();
        assertThat(srcCamel.resolve("hello.camel.yaml")).isRegularFile();
    }

    /**
     * CAMEL-28407: in dev mode, the application.properties that the export writes is not replaced by a symbolic link to
     * an application.properties of the user, which the run (Quarkus) appends to, while the routes are still links.
     */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void shouldNotLinkGeneratedApplicationPropertiesInDevMode() throws Exception {
        // no application.properties in the base directory: the one of the user is in another directory
        Path profile = tempDir.resolve("application.properties");
        Path other = Files.createDirectories(tempDir.resolve("other"));
        Path userProps = other.resolve("application.properties");
        Files.writeString(userProps, "greeting=hey\n");
        Path route = tempDir.resolve("hello.camel.yaml");
        Files.writeString(route, "- from:\n    uri: timer:tick\n");
        Path settings = tempDir.resolve(".camel-jbang-run.properties");
        Files.writeString(settings,
                "camel.main.routesIncludePattern=file:" + propertyPath(route) + "\n"
                                    + "camel.component.properties.location=file:" + propertyPath(userProps) + "\n");

        Path build = tempDir.resolve("build");
        Path export = tempDir.resolve("export");
        Path srcRoot = Files.createDirectories(build.resolve("src/main/java"));
        Path srcResources = Files.createDirectories(build.resolve("src/main/resources"));
        Path srcCamel = Files.createDirectories(srcResources.resolve("camel"));
        Path srcKamelets = Files.createDirectories(srcResources.resolve("kamelets"));
        TestableExport cmd = new TestableExport(true);
        cmd.runCopySourceFiles(settings, profile, srcRoot, srcRoot, srcResources, srcCamel, srcKamelets);
        cmd.runCopySettingsAndProfile(settings, profile, srcResources);
        PathUtils.copyDirectory(build, export);
        cmd.createDeferredSymlinks(build, export);

        Path appProps = export.resolve("src/main/resources/application.properties");
        assertThat(appProps).isRegularFile();
        assertThat(Files.isSymbolicLink(appProps)).as("%s should not be a symbolic link", appProps).isFalse();
        // the properties of the user are in the application.properties that the export writes
        assertThat(appProps).content().contains("greeting=hey");
        Files.writeString(appProps, "\n# logging to file\n", StandardOpenOption.APPEND);
        assertThat(userProps).hasContent("greeting=hey");

        Path link = export.resolve("src/main/resources/camel/hello.camel.yaml");
        assertThat(Files.isSymbolicLink(link)).as("%s should be a symbolic link", link).isTrue();
        assertThat(Files.readSymbolicLink(link)).isEqualTo(route.toAbsolutePath());
    }

    /**
     * CAMEL-28407: an application.properties from another directory, next to the profile, would also be the
     * application.properties of the project: the export fails, rather than losing the keys of one of them.
     */
    @Test
    void shouldFailWithApplicationPropertiesBesideProfile() throws Exception {
        Path profile = tempDir.resolve("application.properties");
        Files.writeString(profile, "greeting=hey\n");
        Path other = Files.createDirectories(tempDir.resolve("camel")).resolve("application.properties");
        Files.writeString(other, "farewell=bye\n");
        Path settings = tempDir.resolve(".camel-jbang-run.properties");
        Files.writeString(settings,
                "camel.component.properties.location=file:" + propertyPath(profile) + ",file:" + propertyPath(other)
                                    + "\n");

        Path build = tempDir.resolve("build");
        Path srcRoot = Files.createDirectories(build.resolve("src/main/java"));
        Path srcResources = Files.createDirectories(build.resolve("src/main/resources"));
        Path srcCamel = Files.createDirectories(srcResources.resolve("camel"));
        Path srcKamelets = Files.createDirectories(srcResources.resolve("kamelets"));
        TestableExport cmd = new TestableExport();

        assertThatThrownBy(
                () -> cmd.runCopySourceFiles(settings, profile, srcRoot, srcRoot, srcResources, srcCamel, srcKamelets))
                .isInstanceOf(ExportException.class)
                .hasMessageContaining("src/main/resources/application.properties");
    }

    /** The path as the value of a properties file, where a backslash of a Windows path would be an escape. */
    private static String propertyPath(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }

    private Path writeLocalKameletDirSettings(List<Path> dirs, String... kamelets) throws IOException {
        StringBuilder value = new StringBuilder();
        for (Path dir : dirs) {
            if (!value.isEmpty()) {
                value.append(',');
            }
            value.append("file:").append(propertyPath(dir));
        }
        StringBuilder content = new StringBuilder("camel.jbang.localKameletDir=" + value + "\n");
        for (String kamelet : kamelets) {
            content.append("kamelet=").append(kamelet).append('\n');
        }
        Path settings = tempDir.resolve(".camel-jbang-run.properties");
        Files.writeString(settings, content);
        return settings;
    }

    /**
     * CAMEL-28975: the files in subfolders that a route refers to by their path are exported with their folder, and so
     * are the files that these refer to. Other files in subfolders are not exported.
     */
    @Test
    void shouldExportTheFilesInSubfoldersThatTheRoutesUse() throws Exception {
        Path route = write("app/hello.camel.yaml", """
                # not used: map/comment.groovy
                - rest:
                    openApi:
                      specification: api/openapi.yaml
                - route:
                    from:
                      uri: direct:hello
                      steps:
                        - transform:
                            groovy: "resource:classpath:map/hello.groovy"
                        - to:
                            uri: xslt
                            parameters:
                              resourceUri: xsl/a.xsl
                        - to: "velocity:mail/hello.html?contentCache=true"
                        - to: "file:data/in.txt"
                """);
        Path readme = write("app/README.md", "see map/unused.groovy");
        write("app/map/hello.groovy", "'hello'");
        write("app/map/comment.groovy", "'comment'");
        write("app/map/unused.groovy", "'unused'");
        write("app/api/openapi.yaml", "schema:\n  $ref: 'types.yaml#/Hello'\n");
        write("app/api/types.yaml", "Hello:\n  type: string\n");
        write("app/xsl/a.xsl", "<xsl:include href=\"inc/b.xsl\"/>");
        write("app/xsl/inc/b.xsl", "<xsl:import href=\"../c.xsl\"/>");
        write("app/xsl/c.xsl", "<c/>");
        write("app/mail/hello.html", "<p>hello</p>");
        write("app/data/in.txt", "in");
        Path settings = write(".camel-jbang-run.properties",
                "camel.main.routesIncludePattern=file:" + propertyPath(route) + "\n"
                                                             + "camel.jbang.classpathFiles=" + propertyPath(readme) + "\n");

        assertThat(exportedResources(settings)).containsExactlyInAnyOrder("README.md", "camel/hello.camel.yaml",
                "map/hello.groovy", "api/openapi.yaml", "api/types.yaml", "xsl/a.xsl", "xsl/inc/b.xsl", "xsl/c.xsl",
                "mail/hello.html");
    }

    /**
     * CAMEL-28975: the modules that a DataWeave script imports are exported too, which it refers to by name.
     */
    @Test
    void shouldExportTheModulesOfADataWeaveScript() throws Exception {
        Path route = write("app/hello.camel.yaml", """
                - route:
                    from:
                      uri: direct:hello
                      steps:
                        - transform:
                            dataweave: "resource:classpath:dw/hello.dwl"
                """);
        write("app/dw/hello.dwl", """
                %dw 2.0
                import truncate from modules::Text
                import * from dw::core::Strings
                ---
                truncate(shared::util::Dates::today(), 5)
                """);
        write("app/modules/Text.dwl", "import pad from modules::Pad\nfun truncate(t, n) = t");
        write("app/modules/Pad.dwl", "fun pad(t) = t");
        write("app/modules/Unused.dwl", "fun unused(t) = t");
        write("app/shared/util/Dates.dwl", "fun today() = now()");
        Path settings = write(".camel-jbang-run.properties",
                "camel.main.routesIncludePattern=file:" + propertyPath(route) + "\n");

        assertThat(exportedResources(settings)).containsExactlyInAnyOrder("camel/hello.camel.yaml", "dw/hello.dwl",
                "modules/Text.dwl", "modules/Pad.dwl", "shared/util/Dates.dwl");
    }

    /**
     * CAMEL-28975: a file in a subfolder that is given to the export keeps its folder when a route refers to it with
     * the folder, else it is exported by its name.
     */
    @Test
    void shouldKeepTheFolderOfAGivenFileThatTheRoutesUse() throws Exception {
        Path route = write("app/hello.camel.yaml", """
                - route:
                    from:
                      uri: direct:hello
                      steps:
                        - transform:
                            groovy: "resource:classpath:map/hello.groovy"
                        - to: "velocity:hello.vm"
                        - to: "json-validator:schema/hello.json"
                """);
        Path groovy = write("app/map/hello.groovy", "'hello'");
        Path compiled = write("app/src/Greeting.groovy", "class Greeting {}");
        Path template = write("app/mail/hello.vm", "hello");
        Path schema = write("app/schema/hello.json", "{}");
        Path settings = write(".camel-jbang-run.properties",
                "camel.main.routesIncludePattern=file:" + propertyPath(route) + "\n"
                                                             + "camel.jbang.groovyFiles=file:" + propertyPath(groovy)
                                                             + ",file:" + propertyPath(compiled) + "\n"
                                                             + "camel.jbang.classpathFiles=" + propertyPath(template)
                                                             + "," + propertyPath(schema) + "\n");

        assertThat(exportedResources(settings)).containsExactlyInAnyOrder("camel/hello.camel.yaml", "map/hello.groovy",
                "camel-groovy/Greeting.groovy", "hello.vm", "schema/hello.json");
    }

    /**
     * CAMEL-28975: a route given from a subfolder is exported without that folder, and so is a file next to it that it
     * refers to by its name.
     */
    @Test
    void shouldNotKeepTheFolderOfAGivenRouteForTheFilesNextToIt() throws Exception {
        Path route = write("app/routes/hello.camel.yaml", """
                - route:
                    from:
                      uri: direct:hello
                      steps:
                        - to: "velocity:hello.vm"
                """);
        Path template = write("app/routes/hello.vm", "hello");
        Path settings = write(".camel-jbang-run.properties",
                "camel.main.routesIncludePattern=file:" + propertyPath(route) + "\n"
                                                             + "camel.jbang.classpathFiles=" + propertyPath(template)
                                                             + "\n");

        assertThat(exportedResources(settings)).containsExactlyInAnyOrder("camel/hello.camel.yaml", "hello.vm");
    }

    private Path write(String name, String content) throws IOException {
        Path file = tempDir.resolve(name);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }

    /** The files in src/main/resources of an export of the integration in the directory app. */
    private List<String> exportedResources(Path settings) throws Exception {
        TestableExport cmd = new TestableExport();
        cmd.request.baseDir = tempDir.resolve("app");
        Path build = tempDir.resolve("build");
        runCopySourceFiles(cmd, settings, build);
        Path resources = build.resolve("src/main/resources");
        try (var files = Files.walk(resources)) {
            return files.filter(Files::isRegularFile).map(f -> resources.relativize(f).toString().replace('\\', '/'))
                    .filter(f -> !f.equals("log4j2.properties")).toList();
        }
    }

    private void runCopySourceFiles(TestableExport cmd, Path settings, Path build) throws Exception {
        Path srcRoot = Files.createDirectories(build.resolve("src/main/java"));
        Path srcResources = Files.createDirectories(build.resolve("src/main/resources"));
        Path srcCamel = Files.createDirectories(srcResources.resolve("camel"));
        Path srcKamelets = Files.createDirectories(srcResources.resolve("kamelets"));
        Path profile = tempDir.resolve("application.properties");
        Files.writeString(profile, "");
        cmd.runCopySourceFiles(settings, profile, srcRoot, srcRoot, srcResources, srcCamel, srcKamelets);
    }
}
