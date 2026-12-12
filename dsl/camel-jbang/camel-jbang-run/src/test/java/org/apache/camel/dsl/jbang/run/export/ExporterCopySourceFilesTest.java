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
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.dsl.jbang.run.common.PathUtils;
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
 * (CAMEL-26371), a directory given as {@code --local-kamelet-dir} that is copied file by file into the kamelets
 * resource directory, and the JKube fragments (CAMEL-26409).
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
            super(request(symbolicLink), new ExportContext());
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
        String localKameletDirValue = "file:" + dir1.toAbsolutePath() + ",file:" + dir2.toAbsolutePath();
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
        Files.writeString(settings, "camel.jbang.jkubeFiles=" + fragment.toAbsolutePath() + "\n");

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
                "camel.jbang.localKameletDir=file:" + dir1.toAbsolutePath() + "\n"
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
     * A directory whose name has a dot is copied file by file into the kamelets resource directory. In dev mode each of
     * those files becomes a symbolic link to its source, and the kamelets directory stays a directory: it used to be
     * registered as one link, and creating it failed with a DirectoryNotEmptyException (regression of CAMEL-23293).
     */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void shouldLinkEachFileOfDottedLocalKameletDirInDevMode() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("sources/demo-1.0"));
        Path route = dir.resolve("hello.camel.yaml");
        Files.writeString(route, "- from:\n    uri: timer:tick\n");
        Path kamelet = dir.resolve("my-source.kamelet.yaml");
        Files.writeString(kamelet, "apiVersion: camel.apache.org/v1\nkind: Kamelet\n");

        Path settings = writeLocalKameletDirSettings(dir);
        Path build = tempDir.resolve("build");
        Path export = tempDir.resolve("export");
        TestableExport cmd = new TestableExport(true);
        runCopySourceFiles(cmd, settings, build);
        PathUtils.copyDirectory(build, export);
        cmd.createDeferredSymlinks(build, export);

        Path kamelets = export.resolve("src/main/resources/kamelets");
        assertThat(kamelets).isDirectory();
        assertThat(Files.isSymbolicLink(kamelets)).isFalse();
        for (Path source : new Path[] { route, kamelet }) {
            Path link = kamelets.resolve(source.getFileName());
            assertThat(Files.isSymbolicLink(link)).as("%s should be a symbolic link", link).isTrue();
            assertThat(Files.readSymbolicLink(link)).isEqualTo(source.toAbsolutePath());
        }
    }

    /**
     * Two directories whose names have a dot are copied file by file into the kamelets resource directory: each claims
     * its files, not the kamelets directory, so they do not conflict.
     */
    @Test
    void shouldExportFilesOfTwoDottedLocalKameletDirs() throws Exception {
        Path dir1 = Files.createDirectories(tempDir.resolve("sources/a-1.0"));
        Files.writeString(dir1.resolve("x.kamelet.yaml"), "apiVersion: camel.apache.org/v1\nkind: Kamelet\n");
        Path dir2 = Files.createDirectories(tempDir.resolve("sources/b-2.0"));
        Files.writeString(dir2.resolve("y.kamelet.yaml"), "apiVersion: camel.apache.org/v1\nkind: Kamelet\n");

        Path build = tempDir.resolve("build");
        runCopySourceFiles(new TestableExport(), writeLocalKameletDirSettings(dir1, dir2), build);

        Path kamelets = build.resolve("src/main/resources/kamelets");
        assertThat(kamelets.resolve("x.kamelet.yaml")).isRegularFile();
        assertThat(kamelets.resolve("y.kamelet.yaml")).isRegularFile();
    }

    /**
     * A file with the same name in two directories would be the same file of the project: the export fails instead of
     * losing one of them (CAMEL-26912).
     */
    @Test
    void shouldFailForSameFileInTwoDottedLocalKameletDirs() throws Exception {
        Path dir1 = Files.createDirectories(tempDir.resolve("sources/a-1.0"));
        Path file1 = dir1.resolve("same.kamelet.yaml");
        Files.writeString(file1, "apiVersion: camel.apache.org/v1\nkind: Kamelet\n");
        Path dir2 = Files.createDirectories(tempDir.resolve("sources/b-2.0"));
        Path file2 = dir2.resolve("same.kamelet.yaml");
        Files.writeString(file2, "apiVersion: camel.apache.org/v1\nkind: Kamelet\n");

        Path settings = writeLocalKameletDirSettings(dir1, dir2);
        Path build = tempDir.resolve("build");

        assertThatThrownBy(() -> runCopySourceFiles(new TestableExport(), settings, build))
                .isInstanceOf(ExportException.class)
                .hasMessageContaining(file1.toAbsolutePath().toString())
                .hasMessageContaining(file2.toAbsolutePath().toString())
                .hasMessageContaining("kamelets/same.kamelet.yaml");
    }

    private Path writeLocalKameletDirSettings(Path... dirs) throws IOException {
        StringBuilder value = new StringBuilder();
        for (Path dir : dirs) {
            if (!value.isEmpty()) {
                value.append(',');
            }
            value.append("file:").append(dir.toAbsolutePath());
        }
        Path settings = tempDir.resolve(".camel-jbang-run.properties");
        Files.writeString(settings, "camel.jbang.localKameletDir=" + value + "\n");
        return settings;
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
