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
package org.apache.camel.maven.packaging;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

public class PrepareCatalogMojoTest {

    @TempDir
    Path tempDir;

    @Test
    void extractArtifactIdStandardPom() throws IOException {
        Path moduleDir = tempDir.resolve("camel-box-component");
        Files.createDirectories(moduleDir);
        String pomContent = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <parent>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-box-parent</artifactId>
                        <version>4.24.0-SNAPSHOT</version>
                    </parent>
                    <artifactId>camel-box</artifactId>
                    <packaging>jar</packaging>
                </project>
                """;
        Files.writeString(moduleDir.resolve("pom.xml"), pomContent);

        String artifactId = PrepareCatalogMojo.extractArtifactId(moduleDir);
        assertThat(artifactId).isEqualTo("camel-box");
    }

    @Test
    void extractArtifactIdSingleLineParent() throws IOException {
        Path moduleDir = tempDir.resolve("camel-salesforce-component");
        Files.createDirectories(moduleDir);
        String pomContent = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <parent><artifactId>camel-salesforce-parent</artifactId></parent>
                    <artifactId>camel-salesforce</artifactId>
                </project>
                """;
        Files.writeString(moduleDir.resolve("pom.xml"), pomContent);

        String artifactId = PrepareCatalogMojo.extractArtifactId(moduleDir);
        assertThat(artifactId).isEqualTo("camel-salesforce");
    }

    @Test
    void extractArtifactIdFallsBackToDirectoryNameWhenNoPom() {
        Path moduleDir = tempDir.resolve("camel-custom-dir");
        String artifactId = PrepareCatalogMojo.extractArtifactId(moduleDir);
        assertThat(artifactId).isEqualTo("camel-custom-dir");
    }

    @Test
    void extractArtifactIdFallsBackToDirectoryNameWhenNoArtifactIdOutsideParent() throws IOException {
        Path moduleDir = tempDir.resolve("camel-no-artifact-id");
        Files.createDirectories(moduleDir);
        String pomContent = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <parent>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-parent</artifactId>
                        <version>4.24.0-SNAPSHOT</version>
                    </parent>
                </project>
                """;
        Files.writeString(moduleDir.resolve("pom.xml"), pomContent);

        String artifactId = PrepareCatalogMojo.extractArtifactId(moduleDir);
        assertThat(artifactId).isEqualTo("camel-no-artifact-id");
    }
}
