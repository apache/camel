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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * CAMEL-29001: a folder with several applications, which run on their own.
 */
class ProjectOverviewApplicationsTest {

    private static final DefaultCamelCatalog CATALOG = new DefaultCamelCatalog();

    @TempDir
    Path dir;

    private static String routes(String main) {
        return """
                - route:
                    id: %s
                    from:
                      uri: timer:%s
                      steps:
                        - to:
                            uri: direct:%s
                """.formatted(main, main, "error-response") + target("error-response");
    }

    private static String target(String id) {
        return """
                - route:
                    id: %s
                    from:
                      uri: direct:error-response
                      steps:
                        - log:
                            message: hello
                """.formatted(id);
    }

    private void file(String name) throws IOException {
        Path file = dir.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "");
    }

    @Test
    void twoApplicationsCanUseTheSameRouteId() throws Exception {
        file("one/application.properties");
        file("two/pom.xml");

        ProjectOverview.Overview o = ProjectOverview.analyze(dir,
                Map.of("one/routes.camel.yaml", routes("a"),
                        "two/src/main/resources/camel/routes.camel.yaml", routes("b")),
                CATALOG);

        assertThat(o.findings()).extracting(ProjectOverview.Finding::kind).doesNotContain("duplicate-id");
    }

    @Test
    void theSameRouteIdTwiceInOneApplicationIsAnError() throws Exception {
        file("one/pom.xml");
        file("one/src/main/resources/application.properties");

        ProjectOverview.Overview o = ProjectOverview.analyze(dir,
                Map.of("one/src/main/resources/camel/routes.camel.yaml", routes("a"),
                        // the resources folder is not an application of its own
                        "one/routes/more.camel.yaml", target("a")),
                CATALOG);

        assertThat(o.findings()).filteredOn(f -> "duplicate-id".equals(f.kind())).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("Route id a is used 2 times"));
    }

    @Test
    void aFolderWithoutAnApplicationIsOne() {
        ProjectOverview.Overview o = ProjectOverview.analyze(dir,
                Map.of("one/routes.camel.yaml", routes("a"), "two/routes.camel.yaml", routes("b")), CATALOG);

        assertThat(o.findings()).extracting(ProjectOverview.Finding::kind).contains("duplicate-id");
    }

    @Test
    void aDirectEndpointIsTheOneOfItsOwnApplication() throws Exception {
        file("one/application.properties");
        file("two/application.properties");

        ProjectOverview.Overview o = ProjectOverview.analyze(dir,
                Map.of("one/routes.camel.yaml", routes("a").replace("id: error-response", "id: one-error"),
                        "two/routes.camel.yaml", routes("b").replace("id: error-response", "id: two-error")),
                CATALOG);

        assertThat(o.links()).extracting(ProjectOverview.Link::from, ProjectOverview.Link::to)
                .containsExactlyInAnyOrder(tuple("a", "one-error"), tuple("b", "two-error"));
    }
}
