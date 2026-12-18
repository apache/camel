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

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.apache.camel.dsl.jbang.core.common.PathUtils;
import org.apache.camel.dsl.jbang.core.common.Printer;
import org.apache.camel.dsl.jbang.core.common.StringPrinter;
import org.apache.camel.util.FileUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link ExportBaseCommand#copySourceFiles} focusing on the multi-directory {@code --local-kamelet-dir}
 * handling (CAMEL-26371), and a directory given as {@code --local-kamelet-dir} that is copied file by file into the
 * kamelets resource directory (CAMEL-28288).
 *
 * <p>
 * Each test constructs a minimal settings file and calls {@code copySourceFiles} directly, bypassing the full Maven
 * export pipeline so the tests run fast and without network access.
 */
class ExportBaseCommandCopySourceFilesTest {

    /** Thin subclass that exposes {@code copySourceFiles} for testing. */
    private static class TestableExport extends ExportCamelMain {
        TestableExport() {
            this(false);
        }

        TestableExport(boolean symbolicLink) {
            this(symbolicLink, null);
        }

        TestableExport(boolean symbolicLink, Printer printer) {
            super(printer != null ? new CamelJBangMain().withPrinter(printer) : new CamelJBangMain());
            // copySourceFiles calls mavenResolver.repos() and PluginHelper; initialise
            // both so the tests don't need a Maven resolver or plugin infrastructure.
            mavenResolver = new MavenResolverMixin();
            skipPlugins = true;
            this.symbolicLink = symbolicLink;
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
        // a backslash of a Windows path would be an escape in the properties file
        String localKameletDirValue = "file:" + slashes(dir1) + ",file:" + slashes(dir2);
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
                "camel.jbang.localKameletDir=file:" + slashes(dir1) + "\n"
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
     * registered as one link, and creating it failed with a DirectoryNotEmptyException (CAMEL-28288).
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
     * Where symbolic links cannot be created, such as on Windows without the privilege for it, the files of the project
     * stay copies of the sources, and the user is told once (CAMEL-28391).
     */
    @Test
    void shouldKeepTheCopiesWhenSymbolicLinksCannotBeCreatedInDevMode() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("sources/demo-1.0"));
        Path a = Files.writeString(dir.resolve("a.kamelet.yaml"), "from a");
        Path b = Files.writeString(dir.resolve("b.kamelet.yaml"), "from b");

        Path build = tempDir.resolve("build");
        Path export = tempDir.resolve("export");
        StringPrinter printer = new StringPrinter();
        TestableExport cmd = new TestableExport(true, printer) {
            @Override
            void createSymbolicLink(Path link, Path source) throws IOException {
                throw new FileSystemException(link.toString(), null, "A required privilege is not held by the client");
            }
        };
        // as camel run exports
        cmd.quiet = true;
        runCopySourceFiles(cmd, writeLocalKameletDirSettings(dir), build);
        PathUtils.copyDirectory(build, export);
        cmd.createDeferredSymlinks(build, export);

        Path kamelets = export.resolve("src/main/resources/kamelets");
        try (var files = Files.list(kamelets)) {
            assertThat(files).containsExactlyInAnyOrder(kamelets.resolve("a.kamelet.yaml"), kamelets.resolve("b.kamelet.yaml"));
        }
        assertThat(kamelets.resolve("a.kamelet.yaml")).hasSameTextualContentAs(a);
        assertThat(kamelets.resolve("b.kamelet.yaml")).hasSameTextualContentAs(b);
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
        TestableExport cmd = new TestableExport(true, printer) {
            @Override
            void createSymbolicLink(Path link, Path source) throws IOException {
                // a file instead of a link, as Windows may not allow links: it also fails when the link exists
                Files.writeString(link, "link to " + source.getFileName(), StandardOpenOption.CREATE_NEW);
            }
        };
        runCopySourceFiles(cmd, writeLocalKameletDirSettings(dir), build);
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

    private Path writeLocalKameletDirSettings(Path dir) throws IOException {
        Path settings = tempDir.resolve(".camel-jbang-run.properties");
        Files.writeString(settings, "camel.jbang.localKameletDir=file:" + slashes(dir) + "\n");
        return settings;
    }

    /**
     * The absolute path with forward slashes: a backslash of a Windows path would be an escape in the properties file.
     */
    private static String slashes(Path dir) {
        return dir.toAbsolutePath().toString().replace('\\', '/');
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
