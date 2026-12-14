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
import java.util.ArrayList;
import java.util.List;

import org.apache.camel.tooling.maven.MavenGav;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * What a dependency with a scope other than compile brings is not reported as required, but is still downloaded and
 * added to the classpath. Dependencies are downloaded from a local file repository.
 */
class MavenDependencyDownloaderScopeTest {

    @TempDir
    Path dir;

    private MavenDependencyDownloader downloader;
    private DependencyDownloaderClassLoader classLoader;
    private final List<String> required = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        Path repo = Files.createDirectories(dir.resolve("repo"));
        // a -> common -> deep, other -> common
        writeJar(repo, "a", "common");
        writeJar(repo, "common", "deep");
        writeJar(repo, "deep", null);
        writeJar(repo, "other", "common");
        Path settings = Files.writeString(dir.resolve("settings.xml"),
                "<settings><localRepository>" + dir.resolve("local") + "</localRepository></settings>");

        classLoader = new DependencyDownloaderClassLoader(getClass().getClassLoader());
        downloader = new MavenDependencyDownloader();
        downloader.setClassLoader(classLoader);
        downloader.setMavenCentralEnabled(false);
        downloader.setMavenApacheSnapshotEnabled(false);
        downloader.setMavenSettings(settings.toString());
        downloader.setRepositories(repo.toUri().toString());
        downloader.addDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadDependency(String groupId, String artifactId, String version) {
                required.add(artifactId);
            }

            @Override
            public void onDownloadedDependency(String groupId, String artifactId, String version) {
            }

            @Override
            public void onAlreadyDownloadedDependency(String groupId, String artifactId, String version) {
            }
        });
        downloader.start();
    }

    @AfterEach
    void tearDown() throws Exception {
        downloader.stop();
        classLoader.close();
    }

    @Test
    void whatACompileDependencyBringsIsReported() {
        downloader.downloadDependencies(List.of(gav("a", "compile")), true);
        assertEquals(List.of("a"), required);

        // as the downloads after it ask for it
        downloader.downloadDependency("org.example.scope", "common", "1.0");
        downloader.downloadDependency("org.example.scope", "deep", "1.0");

        assertEquals(List.of("a", "common", "deep"), required);
        assertEquals(List.of("a-1.0.jar", "common-1.0.jar", "deep-1.0.jar"), jars());
    }

    @Test
    void whatADependencyWithoutScopeBringsIsReported() {
        downloader.downloadDependencies(List.of(gav("a", null)), true);
        downloader.downloadDependency("org.example.scope", "common", "1.0");

        assertEquals(List.of("a", "common"), required);
    }

    @Test
    void whatARuntimeDependencyBringsIsNotReported() {
        downloader.downloadDependencies(List.of(gav("a", "runtime")), true);

        // it is, with all it brings, on the classpath
        assertEquals(List.of("a"), required);
        assertEquals(List.of("a-1.0.jar", "common-1.0.jar", "deep-1.0.jar"), jars());

        // and what the downloads after it ask for is not reported either, nor downloaded again
        downloader.downloadDependency("org.example.scope", "common", "1.0");
        downloader.downloadDependency("org.example.scope", "deep", "1.0");

        assertEquals(List.of("a"), required);
        assertEquals(List.of("a-1.0.jar", "common-1.0.jar", "deep-1.0.jar"), jars());
    }

    @Test
    void whatAnotherDependencyAsksForIsReported() {
        downloader.downloadDependencies(List.of(gav("a", "runtime")), true);
        // another dependency of its own, without a scope
        downloader.downloadDependencies(List.of(gav("other", null)), true);

        assertEquals(List.of("a", "other"), required);
        assertEquals(List.of("a-1.0.jar", "common-1.0.jar", "deep-1.0.jar", "other-1.0.jar"), jars());
    }

    @Test
    void aScopeOtherThanRuntimeAlsoHidesWhatItBrings() {
        downloader.downloadDependencies(List.of(gav("a", "provided")), true);
        downloader.downloadDependency("org.example.scope", "common", "1.0");

        assertEquals(List.of("a"), required);
    }

    @Test
    void dependenciesWithAndWithoutScopeAreBothReported() {
        downloader.downloadDependencies(List.of(gav("a", "runtime"), gav("other", null)), true);

        // both are reported, what they bring is not, and all of it is on the classpath
        assertEquals(List.of("a", "other"), required);
        assertEquals(List.of("a-1.0.jar", "common-1.0.jar", "deep-1.0.jar", "other-1.0.jar"), jars());
    }

    private static MavenGav gav(String artifactId, String scope) {
        MavenGav gav = MavenGav.fromCoordinates("org.example.scope", artifactId, "1.0", null, null);
        gav.setScope(scope);
        return gav;
    }

    private List<String> jars() {
        return classLoader.getDownloaded().stream().sorted().toList();
    }

    private static void writeJar(Path repo, String artifactId, String dependency) throws Exception {
        Path dir = Files.createDirectories(repo.resolve("org/example/scope/" + artifactId + "/1.0"));
        String deps = dependency == null
                ? ""
                : """
                          <dependencies>
                            <dependency><groupId>org.example.scope</groupId><artifactId>%s</artifactId><version>1.0</version></dependency>
                          </dependencies>
                        """
                        .formatted(dependency);
        Files.writeString(dir.resolve(artifactId + "-1.0.pom"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>org.example.scope</groupId>
                  <artifactId>%s</artifactId>
                  <version>1.0</version>
                %s</project>
                """.formatted(artifactId, deps));
        Files.writeString(dir.resolve(artifactId + "-1.0.jar"), artifactId);
    }
}
