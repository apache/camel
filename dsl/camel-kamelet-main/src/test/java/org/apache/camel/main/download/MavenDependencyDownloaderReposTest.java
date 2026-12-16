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
package org.apache.camel.main.download;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Repositories that are not an absolute URL (an unresolved {@code #repos} placeholder of the Camel CLI, a relative
 * path, a URL with a space) are skipped, and the other repositories are still used.
 */
class MavenDependencyDownloaderReposTest {

    // an unresolved placeholder, a relative path and a character that a URI does not allow
    private static final String INVALID_REPOS = "#repos,./local-repo,my repo";

    @TempDir
    Path dir;

    private Path repo;
    private Path settings;
    private MavenDependencyDownloader downloader;
    private DependencyDownloaderClassLoader classLoader;

    @BeforeEach
    void setUp() throws Exception {
        repo = Files.createDirectories(dir.resolve("repo"));
        writeJar(repo, "a", "1.0");
        settings = Files.writeString(dir.resolve("settings.xml"),
                "<settings><localRepository>" + dir.resolve("local") + "</localRepository></settings>");
    }

    @AfterEach
    void tearDown() throws Exception {
        if (downloader != null) {
            downloader.stop();
        }
        if (classLoader != null) {
            classLoader.close();
        }
    }

    @Test
    void invalidRepositoriesAreSkipped() {
        start(INVALID_REPOS + "," + repo.toUri());

        downloader.downloadDependency("org.example.repos", "a", "1.0");

        assertEquals(List.of("a-1.0.jar"), List.copyOf(classLoader.getDownloaded()));
    }

    @Test
    void invalidExtraRepositoriesAreSkipped() {
        start(repo.toUri().toString());

        downloader.downloadDependency("org.example.repos", "a", "1.0", INVALID_REPOS);

        assertEquals(List.of("a-1.0.jar"), List.copyOf(classLoader.getDownloaded()));
    }

    private void start(String repositories) {
        classLoader = new DependencyDownloaderClassLoader(getClass().getClassLoader());
        downloader = new MavenDependencyDownloader();
        downloader.setClassLoader(classLoader);
        downloader.setMavenCentralEnabled(false);
        downloader.setMavenApacheSnapshotEnabled(false);
        downloader.setMavenSettings(settings.toString());
        downloader.setRepositories(repositories);
        downloader.start();
    }

    private static void writeJar(Path repo, String artifactId, String version) throws Exception {
        Path dir = Files.createDirectories(repo.resolve("org/example/repos/" + artifactId + "/" + version));
        Files.writeString(dir.resolve(artifactId + "-" + version + ".pom"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>org.example.repos</groupId>
                  <artifactId>%s</artifactId>
                  <version>%s</version>
                </project>
                """.formatted(artifactId, version));
        Files.writeString(dir.resolve(artifactId + "-" + version + ".jar"), artifactId);
    }
}
