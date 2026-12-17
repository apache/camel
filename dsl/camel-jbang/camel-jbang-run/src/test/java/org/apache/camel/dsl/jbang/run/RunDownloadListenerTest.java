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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The dependencies, with their scope, that the run settings get from the downloads.
 */
class RunDownloadListenerTest {

    @TempDir
    Path dir;

    private RunSettings settings;
    private RunDownloadListener listener;

    @BeforeEach
    void setUp() {
        settings = new RunSettings(dir);
        listener = new RunDownloadListener(settings);
    }

    @Test
    void dependencyWithoutScope() throws Exception {
        listener.onDownloadDependency("org.apache.camel", "camel-log", "4.11.0", null);

        assertThat(dependencies()).containsExactly("mvn:org.apache.camel:camel-log:4.11.0");
    }

    @Test
    void dependencyWithScope() throws Exception {
        listener.onDownloadDependency("org.apache.camel", "camel-log", "4.11.0", "runtime");

        assertThat(dependencies()).containsExactly("mvn@runtime:org.apache.camel:camel-log:4.11.0");
    }

    @Test
    void dependencyWithScopeWithoutVersion() throws Exception {
        listener.onDownloadDependency("org.apache.camel", "camel-log", null, "runtime");

        assertThat(dependencies()).containsExactly("mvn@runtime:org.apache.camel:camel-log");
    }

    @Test
    void alreadyDownloadedDependencyIsRegisteredWithItsScope() throws Exception {
        listener.onAlreadyDownloadedDependency("org.apache.camel", "camel-log", "4.11.0", "runtime");

        assertThat(dependencies()).containsExactly("mvn@runtime:org.apache.camel:camel-log:4.11.0");
    }

    @Test
    void sameDependencyWithAnotherScopeIsRegisteredAgain() throws Exception {
        listener.onDownloadDependency("org.apache.camel", "camel-log", "4.11.0", null);
        listener.onDownloadDependency("org.apache.camel", "camel-log", "4.11.0", null);
        listener.onDownloadDependency("org.apache.camel", "camel-log", "4.11.0", "runtime");
        listener.onAlreadyDownloadedDependency("org.apache.camel", "camel-log", "4.11.0", "runtime");

        // the same dependency with the same scope is written once
        assertThat(dependencies()).containsExactly(
                "mvn:org.apache.camel:camel-log:4.11.0",
                "mvn@runtime:org.apache.camel:camel-log:4.11.0");
    }

    private List<String> dependencies() throws IOException {
        // java.util.Properties escapes the colons of the values
        return Files.readAllLines(settings.getFile()).stream()
                .filter(line -> line.startsWith("dependency="))
                .map(line -> line.substring("dependency=".length()).replace("\\:", ":"))
                .toList();
    }
}
