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
package org.apache.camel.dsl.jbang.run.common;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class PathUtilsTest {

    @TempDir
    Path dir;

    @Test
    void aSingleDirectory() {
        assertThat(PathUtils.singleDirectory(List.of("."))).isEqualTo(".");
        assertThat(PathUtils.singleDirectory(List.of(dir.toString()))).isEqualTo(dir.toString());
        assertThat(PathUtils.singleDirectory(List.of(dir + "/"))).isEqualTo(dir.toString());
    }

    @Test
    void aSingleDirectoryWithTheFilePrefix() {
        // the prefix was taken for a scheme, so the directory was skipped as a file (CAMEL-28394)
        String path = dir.toString().replace('\\', '/');
        assertThat(PathUtils.singleDirectory(List.of("file:."))).isEqualTo(".");
        assertThat(PathUtils.singleDirectory(List.of("file:src/"))).isEqualTo("src");
        assertThat(PathUtils.singleDirectory(List.of("file:" + dir))).isEqualTo(dir.toString());
        assertThat(PathUtils.singleDirectory(List.of("file:" + path + "/"))).isEqualTo(path);
        assertThat(PathUtils.singleDirectory(List.of(dir.toUri().toString()))).isNotNull()
                .satisfies(d -> assertThat(Path.of(d)).isEqualTo(dir));
    }

    @ParameterizedTest
    @CsvSource({
            "file:routes, routes", "file:./routes, ./routes", "file:/work, /work", "file:///work, /work",
            "file:C:\\work, C:\\work", "file:C:/work, C:/work", "file:, file:", "file://, file://",
            "routes, routes", "C:\\work, C:\\work", "classpath:routes, classpath:routes" })
    void theFilePrefixIsRemoved(String given, String expected) {
        assertThat(PathUtils.withoutFilePrefix(given)).isEqualTo(expected);
    }

    @Test
    void thePathOfAUriIsDecoded() throws Exception {
        // the path of a URI was not decoded (CAMEL-28411)
        Path routes = Files.createDirectories(dir.resolve("my routes"));
        String uri = routes.toUri().toString();
        assertThat(uri).contains("my%20routes");
        assertThat(Path.of(PathUtils.withoutFilePrefix(uri))).isEqualTo(routes);
        assertThat(PathUtils.singleDirectory(List.of(uri))).isEqualTo(routes.toString());

        // a file that has such a name is used as given
        String given = dir.resolve("my%20routes").toString().replace('\\', '/');
        Files.createDirectories(Path.of(given));
        assertThat(Path.of(PathUtils.withoutFilePrefix(uri))).isEqualTo(Path.of(given));
        assertThat(PathUtils.withoutFilePrefix("file:///missing%20routes")).isEqualTo("/missing%20routes");
        assertThat(PathUtils.withoutFilePrefix("file:my%20routes")).isEqualTo("my%20routes");
    }

    @Test
    void theFilePrefixOfTheFilesIsRemoved() throws Exception {
        Path file = Files.writeString(dir.resolve("hello.camel.yaml"), "");
        List<String> files = new ArrayList<>(
                List.of("a.yaml", "file:b.yaml", file.toUri().toString(), "file:routes/*", "classpath:c.yaml"));

        PathUtils.removeFilePrefix(files);

        assertThat(files).hasSize(5).startsWith("a.yaml", "b.yaml").endsWith("file:routes/*", "classpath:c.yaml");
        assertThat(Path.of(files.get(2))).isEqualTo(file);
        // nothing to replace
        PathUtils.removeFilePrefix(List.of("a.yaml"));
        PathUtils.removeFilePrefix(null);
    }

    @Test
    void noSingleDirectory() throws Exception {
        Path file = Files.writeString(dir.resolve("hello.camel.yaml"), "");

        assertThat(PathUtils.singleDirectory(null)).isNull();
        assertThat(PathUtils.singleDirectory(List.of())).isNull();
        assertThat(PathUtils.singleDirectory(List.of(dir.toString(), dir.toString()))).isNull();
        assertThat(PathUtils.singleDirectory(List.of(file.toString()))).isNull();
        assertThat(PathUtils.singleDirectory(List.of(dir.resolve("missing").toString()))).isNull();
        assertThat(PathUtils.singleDirectory(List.of("github:apache:camel"))).isNull();
        // Windows does not allow a wildcard in a path
        assertThat(PathUtils.singleDirectory(List.of(dir + "/*.yaml"))).isNull();
        assertThat(PathUtils.singleDirectory(List.of("C:\\dir\\*.yaml"))).isNull();
        assertThat(PathUtils.singleDirectory(List.of("file:" + file))).isNull();
        assertThat(PathUtils.singleDirectory(List.of("file:"))).isNull();
    }

    @ParameterizedTest
    @CsvSource({
            "C:/dir/, C:/dir", "C:/dir, C:/dir", "dir//, dir", "/, /",
            // C: is the current directory of the drive, not its root
            "C:/, C:/", "C://, C:/", "C:\\, C:\\", "C:, C:" })
    void theTrailingSeparatorIsKeptForTheRootOfADrive(String given, String expected) {
        assertThat(PathUtils.withoutTrailingSeparator(given)).isEqualTo(expected);
    }
}
