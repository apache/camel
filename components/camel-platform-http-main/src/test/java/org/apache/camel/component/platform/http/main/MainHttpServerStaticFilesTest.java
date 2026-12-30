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
package org.apache.camel.component.platform.http.main;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import io.restassured.RestAssured;
import io.restassured.response.Response;
import org.apache.camel.main.Main;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The embedded HTTP server serves the files of camel.server.staticSourceDir.
 */
class MainHttpServerStaticFilesTest {

    // bytes that are not valid UTF-8, as in an image
    private static final byte[] IMAGE = { (byte) 0x89, 'P', 'N', 'G', 13, 10, 0x1a, 10, 0, (byte) 0xff, (byte) 0xfe };

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    @TempDir
    Path dir;

    private Main main;

    @BeforeEach
    void createFiles() throws IOException {
        Files.writeString(dir.resolve("index.html"), "home");
        Files.writeString(dir.resolve("page.html"), "page");
        Files.write(dir.resolve("logo.png"), IMAGE);
        Files.createDirectories(dir.resolve("docs"));
        Files.writeString(dir.resolve("docs/index.html"), "docs");
        Files.createDirectories(dir.resolve("empty"));
        Files.createDirectories(dir.resolve("ui"));
        Files.writeString(dir.resolve("ui/old.html"), "old");
    }

    @AfterEach
    void stopMain() {
        if (main != null) {
            main.stop();
        }
        RestAssured.reset();
    }

    private void startMain(Map<String, String> properties) {
        main = new Main();
        main.addOverrideProperty("camel.server.enabled", "true");
        main.addOverrideProperty("camel.server.port", Integer.toString(port.getPort()));
        main.addOverrideProperty("camel.server.staticEnabled", "true");
        main.addOverrideProperty("camel.server.staticSourceDir", dir.toString());
        properties.forEach(main::addOverrideProperty);
        main.start();
        RestAssured.port = port.getPort();
    }

    private static void assertBody(String path, String expected) {
        Response response = given().when().get(path);
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        assertThat(response.asString()).as(path).isEqualTo(expected);
    }

    @Test
    void filesAreServedFromTheRootPath() {
        startMain(Map.of());

        assertBody("/", "home");
        assertBody("/index.html", "home");
        assertBody("/page.html", "page");
        assertBody("/docs/", "docs");
        assertBody("/empty/", "home");
        assertThat(given().when().get("/missing.html").statusCode()).isEqualTo(404);
    }

    @Test
    void imagesAreNotChanged() {
        startMain(Map.of());

        Response response = given().when().get("/logo.png");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.contentType()).isEqualTo("image/png");
        assertThat(response.asByteArray()).isEqualTo(IMAGE);
    }

    @Test
    void filesAreServedFromAContextPath() {
        startMain(Map.of("camel.server.staticContextPath", "/ui"));

        assertBody("/ui/", "home");
        assertBody("/ui/index.html", "home");
        assertBody("/ui/page.html", "page");
        assertBody("/ui/docs/", "docs");
        // a file in a directory with the name of the context path
        assertBody("/ui/old.html", "old");
        assertThat(given().when().get("/page.html").statusCode()).isEqualTo(404);
    }

    @Test
    void filesAreServedBelowTheServerPath() {
        startMain(Map.of("camel.server.path", "/api", "camel.server.staticContextPath", "/ui/*"));

        assertBody("/api/ui/", "home");
        assertBody("/api/ui/page.html", "page");
    }
}
