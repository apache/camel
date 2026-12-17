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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.dsl.jbang.core.common.ExampleHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An example launched from the TUI runs in a directory of its own, with its files, so its routes find what they read
 * relative to it.
 */
class LaunchManagerExampleTest {

    @Test
    void theExampleOfARunIsFoundByItsName() {
        JsonObject example = LaunchManager.exampleOf(List.of("run", "--example=route/content-based-router"));
        assertThat(example).isNotNull();
        assertThat(example.getString("name")).isEqualTo("route/content-based-router");
        // by its short name too, when that is unique
        assertThat(LaunchManager.exampleOf(List.of("run", "--example=content-based-router"))).isNotNull();
    }

    @Test
    void theFolderOfAnExampleHasItsCitrusTestOnlyWhenAskedFor() throws Exception {
        JsonObject example = LaunchManager.exampleOf(List.of("run", "--example=quick-start/rest-api"));
        assertThat(example).isNotNull();
        assertThat(ExampleHelper.isBundled(example)).isTrue();

        Path withTests = LaunchManager.exampleFolder(example, true);
        Path without = LaunchManager.exampleFolder(example, false);
        try {
            assertThat(withTests.resolve("rest-api.camel.yaml")).isRegularFile();
            assertThat(withTests.resolve("test/rest-api.citrus.it.yaml")).isRegularFile();
            assertThat(CitrusTestRuns.integrationName(withTests.resolve("test/rest-api.citrus.it.yaml")))
                    .isEqualTo("rest-api");
            assertThat(RunOptionsForm.citrusTests(withTests)).containsExactly("test/rest-api.citrus.it.yaml");
            // a run of the example has the files it runs with
            assertThat(without.resolve("rest-api.camel.yaml")).isRegularFile();
            assertThat(Files.exists(without.resolve("test"))).isFalse();
            // the catalog entry is not changed
            assertThat(ExampleHelper.getFiles(example)).noneMatch(f -> f.startsWith("test/"));
        } finally {
            FileUtil.removeDir(withTests.toFile());
            FileUtil.removeDir(without.toFile());
        }
    }

    @Test
    void otherCommandsAreNoExample() {
        assertThat(LaunchManager.exampleOf(List.of("run", "MyRoute.java"))).isNull();
        assertThat(LaunchManager.exampleOf(List.of("infra", "run", "kafka"))).isNull();
        assertThat(LaunchManager.exampleOf(List.of("run", "--example=does-not-exist"))).isNull();
    }

    @Test
    void theExampleArgumentBecomesItsFilesAndName() {
        List<String> args = List.of("run", "--example=route/content-based-router", "--logging-color=true");
        JsonObject example = LaunchManager.exampleOf(args);

        List<String> answer = LaunchManager.exampleArgs(args, example);

        assertThat(answer).startsWith("run").contains("--logging-color=true", "--name=content-based-router")
                .doesNotContain("--example=route/content-based-router")
                .anyMatch(a -> a.endsWith(".yaml") || a.endsWith(".java") || a.endsWith(".xml"))
                .anyMatch(a -> a.startsWith("orders/"));
        // a name given stays the only one
        assertThat(LaunchManager.exampleArgs(List.of("run", "--example=route/content-based-router", "--name=cbr"), example))
                .contains("--name=cbr").doesNotContain("--name=content-based-router");
    }
}
