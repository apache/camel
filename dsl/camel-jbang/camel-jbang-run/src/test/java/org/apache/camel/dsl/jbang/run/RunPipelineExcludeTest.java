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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.util.AntPathMatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * --exclude for the files of a source directory: camel run ., --source-dir and camel dev (CAMEL-26930).
 */
class RunPipelineExcludeTest {

    @Test
    void theExcludesAreUnderTheSourceDirectory() {
        // the files of the directory have the location file:./sub/b.camel.yaml
        assertThat(RunPipeline.sourceDirExcludePattern(".", List.of("sub/**", "./skip.camel.yaml", "*.xml")))
                .isEqualTo("file:./sub/**,file:./**/skip.camel.yaml,file:./**/*.xml");
        assertThat(RunPipeline.sourceDirExcludePattern("routes/", List.of("old/**")))
                .isEqualTo("file:routes/old/**");
    }

    @Test
    void noExcludesNoPattern() {
        assertThat(RunPipeline.sourceDirExcludePattern(".", List.of())).isNull();
        assertThat(RunPipeline.sourceDirExcludePattern(".", null)).isNull();
        assertThat(RunPipeline.sourceDirExcludePattern(".", List.of(" "))).isNull();
    }

    @Test
    void theExcludesAreLeftOutOfTheReload() {
        assertThat(
                RunPipeline.sourceDirReloadPattern("no-such-folder", null)
                   + RunPipeline.reloadExcludes(List.of("sub/**", "./skip.camel.yaml")))
                .endsWith(",!sub/**,!skip.camel.yaml");
        assertThat(RunPipeline.reloadExcludes(null)).isEmpty();
    }

    /**
     * CAMEL-28996: a pattern with a folder is from the directory of the integration, as it is for camel run.
     */
    @Test
    void theExcludesAreAlsoFromTheDirectoryOfTheIntegration() {
        assertThat(RunPipeline.excludesOfDirectory(Path.of("app"), List.of("./routes/**", "*.xml")))
                .containsExactly("./routes/**", "*.xml", "app/routes/**");
        assertThat(RunPipeline.excludesOfDirectory(Path.of("."), List.of("routes/**"))).containsExactly("routes/**");
    }

    /**
     * CAMEL-29015: camel run of a directory leaves out the folders that camel export leaves out.
     */
    @Test
    void theOtherFoldersOfTheDirectoryAreNotRun(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("routes/target"));
        Files.createDirectories(dir.resolve("old,app/src"));
        Files.writeString(dir.resolve("old,app/pom.xml"), "<project/>");
        Files.createDirectories(dir.resolve("sub/gradle"));
        Files.writeString(dir.resolve("sub/gradle/build.gradle"), "");

        List<String> folders = RunPipeline.sourceDirOtherFolders(dir.toString());
        // a comma separates the patterns
        assertThat(folders).containsExactly("**/target/**", "test/**", "old?app/**", "sub/gradle/**");

        String[] excludes = RunPipeline.sourceDirExcludePattern("app", folders).split(",");
        assertThat(List.of("target/classes/a.yaml", "routes/target/a.yaml", "test/a.yaml", "test/deep/a.yaml",
                "old,app/src/main/resources/camel/a.yaml", "sub/gradle/a.yaml"))
                .allMatch(f -> AntPathMatcher.INSTANCE.anyMatch(excludes, "file:app/" + f));
        // the test folder is that of the directory itself
        assertThat(List.of("a.yaml", "routes/a.yaml", "routes/test/a.yaml", "sub/a.yaml", "mytarget/a.yaml", "target.yaml"))
                .noneMatch(f -> AntPathMatcher.INSTANCE.anyMatch(excludes, "file:app/" + f));

        assertThat(RunPipeline.sourceDirReloadPattern(dir.toString(), null))
                .startsWith("*,!**/target/**,!test/**,!old?app/**,!sub/gradle/**,");
    }

    /**
     * A folder that is given by name is run, also when it is a folder that is left out of the directory it is in.
     */
    @Test
    void aFolderGivenByNameIsRun() {
        for (String dir : List.of("target/classes", "test", "/work/target/app/test")) {
            String[] excludes
                    = RunPipeline.sourceDirExcludePattern(dir, RunPipeline.sourceDirOtherFolders(dir)).split(",");
            assertThat(AntPathMatcher.INSTANCE.anyMatch(excludes, "file:" + dir + "/a.yaml")).isFalse();
            assertThat(AntPathMatcher.INSTANCE.anyMatch(excludes, "file:" + dir + "/sub/a.yaml")).isFalse();
        }
    }
}
