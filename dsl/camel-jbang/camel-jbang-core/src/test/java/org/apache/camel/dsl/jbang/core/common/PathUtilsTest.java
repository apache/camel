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
package org.apache.camel.dsl.jbang.core.common;

import java.nio.file.Files;
import java.nio.file.Path;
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
