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

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28072: the old releases are read relative to the base directory of the project, not the working directory, so
 * the goal works when run with -pl from the root of the repository.
 */
class UpdateCamelReleasesMojoTest {

    @Test
    void oldReleasesAreReadFromTheProjectBaseDir(@TempDir Path baseDir) throws Exception {
        Path dir = baseDir.resolve("src/main/resources/org/apache/camel/catalog/releases");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("old-camel-releases.json"), """
                [{"version": "2.0.0", "date": "2009-08-24", "kind": "legacy"}]""");

        // the working directory of the test (the plugin module) has no such file
        assertThat(Path.of("src/main/resources/org/apache/camel/catalog/releases/old-camel-releases.json")).doesNotExist();

        JsonArray old = UpdateCamelReleasesMojo.processOldReleases(baseDir.toFile());
        assertThat(old).hasSize(1);
        assertThat(((JsonObject) old.get(0)).getString("version")).isEqualTo("2.0.0");
    }
}
