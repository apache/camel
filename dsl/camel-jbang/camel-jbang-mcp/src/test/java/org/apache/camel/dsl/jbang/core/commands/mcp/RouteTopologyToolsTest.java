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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.nio.file.Files;
import java.nio.file.Path;

import io.quarkiverse.mcp.server.ToolCallException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RouteTopologyToolsTest {

    private final RouteTopologyTools tools = new RouteTopologyTools();

    @Test
    void theSourceFilesAreRequired() {
        assertThatThrownBy(() -> render(null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("sourceFiles");
        assertThatThrownBy(() -> render(" , ", null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("sourceFiles");
        assertThatThrownBy(() -> render("/no/such/file.yaml", null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("does not exist");
    }

    @Test
    void aFolderWithoutRouteFiles(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("notes.txt"), "no routes");

        assertThatThrownBy(() -> render(dir.toString(), null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("No route files");
    }

    @Test
    void theTopologyAsJson(@TempDir Path dir) throws Exception {
        Path source = routes(dir);

        RouteTopologyTools.RouteTopologyResult result = render(source.toString(), null, null, null);

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(result.format()).isEqualTo("json");
        assertThat(result.outputFile()).isNull();
        JsonObject topology = (JsonObject) Jsoner.deserialize(result.content());
        assertThat(((JsonArray) topology.get("nodes")).stream().map(n -> ((JsonObject) n).getString("routeId")))
                .containsExactlyInAnyOrder("generator", "orders", "billing");
        JsonArray edges = (JsonArray) topology.get("edges");
        assertThat(edges.stream().map(e -> ((JsonObject) e).getString("fromRouteId") + "->"
                                           + ((JsonObject) e).getString("toRouteId")))
                .contains("generator->orders", "orders->billing");
        // the external systems by default
        assertThat(topology.get("externalEndpoints")).isNotNull();
    }

    @Test
    void withoutTheExternalSystems(@TempDir Path dir) throws Exception {
        Path source = routes(dir);

        RouteTopologyTools.RouteTopologyResult result = tools.camel_render_route_topology(
                source.toString(), null, null, false, null, null, null, null, null, null);

        assertThat(result.success()).as(result.message()).isTrue();
        JsonObject topology = (JsonObject) Jsoner.deserialize(result.content());
        assertThat(topology.get("externalEndpoints")).isNull();
    }

    @Test
    void theRouteFilesOfAFolder(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("generator.camel.yaml"), """
                - route:
                    id: generator
                    from:
                      uri: timer:tick
                      steps:
                        - to:
                            uri: direct:orders
                """);
        Files.writeString(dir.resolve("orders.camel.yaml"), """
                - route:
                    id: orders
                    from:
                      uri: direct:orders
                      steps:
                        - to:
                            uri: log:orders
                """);
        Files.writeString(dir.resolve("readme.txt"), "not a route");

        RouteTopologyTools.RouteTopologyResult result = render(dir.toString(), "unicode", null, null);

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(result.content()).contains("generator").contains("orders").contains("┌");
    }

    @Test
    void theTopologyAsTextAtAZoomLevel(@TempDir Path dir) throws Exception {
        Path source = routes(dir);

        RouteTopologyTools.RouteTopologyResult detailed = render(source.toString(), "unicode", null, null);
        RouteTopologyTools.RouteTopologyResult bare = render(source.toString(), "unicode", "bare", null);
        RouteTopologyTools.RouteTopologyResult fit = render(source.toString(), "unicode", "fit", 3);

        assertThat(detailed.success()).as(detailed.message()).isTrue();
        assertThat(detailed.format()).isEqualTo("unicode");
        assertThat(detailed.content()).contains("┌").contains("orders");
        assertThat(bare.success()).as(bare.message()).isTrue();
        assertThat(bare.content()).contains("● generator").contains("● orders").contains("● billing");
        // in a box there are only spaces before the name
        assertThat(detailed.content()).containsPattern("│ +orders");
        assertThat(bare.content()).doesNotContainPattern("│ +orders");
        assertThat(bare.content().lines().count()).isLessThan(detailed.content().lines().count());
        // no level fits three rows: bare
        assertThat(fit.content()).isEqualTo(bare.content());
    }

    @Test
    void aZoomIsOnlyForText(@TempDir Path dir) throws Exception {
        Path source = routes(dir);

        RouteTopologyTools.RouteTopologyResult result = render(source.toString(), null, "bare", null);

        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("only for a text topology");
    }

    @Test
    void theTextWrittenToAFileToo(@TempDir Path dir) throws Exception {
        Path source = routes(dir);
        Path txt = dir.resolve("out/topology.txt");

        RouteTopologyTools.RouteTopologyResult result = tools.camel_render_route_topology(
                source.toString(), txt.toString(), "ascii", null, null, null, null, null, null, null);

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(result.outputFile()).isEqualTo(txt.toAbsolutePath().toString());
        assertThat(result.content()).isEqualTo(Files.readString(txt)).contains("orders");
        assertThat(result.message()).containsOnlyOnce(txt.toAbsolutePath().toString());
    }

    @Test
    void anImage(@TempDir Path dir) throws Exception {
        Path source = routes(dir);
        Path png = dir.resolve("topology.png");

        RouteTopologyTools.RouteTopologyResult result = tools.camel_render_route_topology(
                source.toString(), png.toString(), "light", null, true, null, null, null, null, null);

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(result.format()).isEqualTo("light");
        assertThat(result.outputFile()).isEqualTo(png.toAbsolutePath().toString());
        assertThat(Files.readAllBytes(png)).startsWith(0x89, 'P', 'N', 'G');
        assertThat(result.content()).isNull();
        assertThat(result.message()).containsOnlyOnce(png.toAbsolutePath().toString());
    }

    @Test
    void anExistingFileThatIsNotATopologyKeepsItsContent(@TempDir Path dir) throws Exception {
        // CAMEL-28885: a route source given as outputFile by mistake is not replaced
        Path source = routes(dir);
        String before = Files.readString(source);

        for (String theme : new String[] { null, "ascii", "light" }) {
            assertThatThrownBy(() -> tools.camel_render_route_topology(
                    source.toString(), source.toString(), theme, null, null, null, null, null, null, null))
                    .isInstanceOf(ToolCallException.class)
                    .hasMessageContaining("already there")
                    .hasMessageContaining("overwrite=true");
        }
        assertThat(Files.readString(source)).isEqualTo(before);
    }

    @Test
    void anImageReplacesAnImage(@TempDir Path dir) throws Exception {
        Path source = routes(dir);
        Path png = dir.resolve("topology.png");
        tools.camel_render_route_topology(source.toString(), png.toString(), "light", null, null, null, null, null, null,
                null);

        RouteTopologyTools.RouteTopologyResult again = tools.camel_render_route_topology(
                source.toString(), png.toString(), "dark", null, null, null, null, null, null, null);

        assertThat(again.success()).as(again.message()).isTrue();
        assertThat(DiagramOutputFile.isPng(png)).isTrue();
    }

    @Test
    void aTextTopologyNamedPngChecksTheTxtFileItWrites(@TempDir Path dir) throws Exception {
        // the command writes a text topology named .png to the .txt file of that name
        Path source = routes(dir);
        Path txt = dir.resolve("notes.txt");
        Files.writeString(txt, "my notes");

        assertThatThrownBy(() -> tools.camel_render_route_topology(
                source.toString(), dir.resolve("notes.png").toString(), "ascii", null, null, null, null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining(txt.toAbsolutePath().toString());
        assertThat(Files.readString(txt)).isEqualTo("my notes");
    }

    @Test
    void aThemeInCapitalsIsText(@TempDir Path dir) throws Exception {
        Path source = routes(dir);
        Path txt = dir.resolve("notes.txt");
        Files.writeString(txt, "my notes");

        RouteTopologyTools.RouteTopologyResult result = render(source.toString(), "UNICODE", null, null);
        assertThat(result.format()).isEqualTo("unicode");
        assertThat(result.content()).contains("orders");
        assertThatThrownBy(() -> tools.camel_render_route_topology(
                source.toString(), dir.resolve("notes.png").toString(), "ASCII", null, null, null, null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining(txt.toAbsolutePath().toString());
        assertThat(Files.readString(txt)).isEqualTo("my notes");
    }

    @Test
    void overwriteReplacesAnyFile(@TempDir Path dir) throws Exception {
        Path source = routes(dir);
        Path json = dir.resolve("topology.json");
        Files.writeString(json, "{}");

        RouteTopologyTools.RouteTopologyResult result = tools.camel_render_route_topology(
                source.toString(), json.toString(), null, null, null, null, null, null, null, true);

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(Files.readString(json)).isEqualTo(result.content()).contains("orders");
    }

    private RouteTopologyTools.RouteTopologyResult render(String sourceFiles, String theme, String zoom, Integer rows) {
        return tools.camel_render_route_topology(sourceFiles, null, theme, null, null, null, zoom, rows, null, null);
    }

    private static Path routes(Path dir) throws Exception {
        Path source = dir.resolve("orders.camel.yaml");
        Files.writeString(source, """
                - route:
                    id: generator
                    from:
                      uri: timer:tick
                      steps:
                        - to:
                            uri: direct:orders
                - route:
                    id: orders
                    from:
                      uri: direct:orders
                      steps:
                        - to:
                            uri: seda:billing
                        - to:
                            uri: kafka:shipping
                - route:
                    id: billing
                    from:
                      uri: seda:billing
                      steps:
                        - to:
                            uri: log:billing
                """);
        return source;
    }
}
