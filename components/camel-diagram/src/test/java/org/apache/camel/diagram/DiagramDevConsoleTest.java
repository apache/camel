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
package org.apache.camel.diagram;

import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.util.Map;

import javax.imageio.ImageIO;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DiagramDevConsoleTest extends CamelTestSupport {

    @Override
    protected boolean useJmx() {
        return true;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("myRoute")
                        .choice()
                        .when(simple("${header.foo} == 'bar'"))
                        .log("Got bar")
                        .otherwise()
                        .log("Got something else")
                        .end()
                        .to("mock:result");

                from("direct:other").routeId("otherRoute")
                        .to("log:other")
                        .to("mock:other");
            }
        };
    }

    private DevConsole resolveConsole() {
        DevConsole console = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("route-diagram");
        assertThat(console).as("route-diagram console should be resolvable").isNotNull();
        assertThat(console.getId()).isEqualTo("route-diagram");
        return console;
    }

    @Test
    void testTextOutputDefault() {
        System.setProperty("java.awt.headless", "true");
        DevConsole console = resolveConsole();
        String text = (String) console.call(DevConsole.MediaType.TEXT);
        assertThat(text).isNotNull()
                .contains("<html>")
                .contains("<meta charset=\"utf-8\">")
                .contains("<camel-route-diagram")
                .contains("src=\"route-structure\"")
                .contains("customElements.define")
                .doesNotContain("src=\"/camel/diagram/")
                .doesNotContain("data:image/png;base64,");
    }

    @Test
    void testTextOutputPngFormat() {
        System.setProperty("java.awt.headless", "true");
        DevConsole console = resolveConsole();
        String text = (String) console.call(DevConsole.MediaType.TEXT, Map.of(DiagramDevConsole.FORMAT, "png"));
        assertThat(text).isNotNull()
                .contains("<html>")
                .contains("data:image/png;base64,")
                .doesNotContain("<camel-route-diagram");
    }

    @Test
    void testTextOutputZoom() {
        DevConsole console = resolveConsole();
        String detailed = (String) console.call(DevConsole.MediaType.TEXT,
                Map.of(DiagramDevConsole.FORMAT, "unicode", DiagramDevConsole.FILTER, "myRoute"));
        String bare = (String) console.call(DevConsole.MediaType.TEXT,
                Map.of(DiagramDevConsole.FORMAT, "unicode", DiagramDevConsole.FILTER, "myRoute",
                        DiagramDevConsole.ZOOM, "bare"));

        // no boxes: each step a mark and its text on one row
        assertThat(detailed).contains("\u2514");
        assertThat(bare).contains("myRoute", "\u25b6 from[direct:start]", "\u25c6 choice").doesNotContain("\u2514");
        assertThat(bare.lines().count()).isLessThan(detailed.lines().count());
    }

    @Test
    void testJsonOutputZoomFit() {
        DevConsole console = resolveConsole();
        JsonObject json = (JsonObject) console.call(DevConsole.MediaType.JSON,
                Map.of(DiagramDevConsole.THEME, "unicode", DiagramDevConsole.FILTER, "myRoute",
                        DiagramDevConsole.ZOOM, "fit", DiagramDevConsole.ROWS, "3"));

        // no level fits three rows: the overview, each step a cell
        assertThat(json.getString("text")).contains("myRoute", "\u25b6").doesNotContain("from[direct:start]");
    }

    @Test
    void testJsonImageZoom() throws Exception {
        System.setProperty("java.awt.headless", "true");
        int detailed = imageHeight(Map.of(DiagramDevConsole.THEME, "light", DiagramDevConsole.FILTER, "myRoute"));
        int overview = imageHeight(Map.of(DiagramDevConsole.THEME, "light", DiagramDevConsole.FILTER, "myRoute",
                DiagramDevConsole.ZOOM, "overview"));
        // the most detailed level in which the image is not taller than the height: the overview here
        int fit = imageHeight(Map.of(DiagramDevConsole.THEME, "light", DiagramDevConsole.FILTER, "myRoute",
                DiagramDevConsole.ZOOM, "fit", DiagramDevConsole.HEIGHT, "10"));

        assertThat(overview).isLessThan(detailed);
        assertThat(fit).isEqualTo(overview);
    }

    private int imageHeight(Map<String, Object> options) throws Exception {
        JsonObject json = (JsonObject) resolveConsole().call(DevConsole.MediaType.JSON, options);
        byte[] png = Base64.getDecoder().decode(json.getString("image"));
        return ImageIO.read(new ByteArrayInputStream(png)).getHeight();
    }

    @Test
    void testTopologyHtmlOutput() {
        System.setProperty("java.awt.headless", "true");
        DevConsole console = resolveConsole();
        String text = (String) console.call(DevConsole.MediaType.TEXT, Map.of(DiagramDevConsole.MODE, "topology"));
        assertThat(text).isNotNull()
                .contains("<html>")
                .contains("<meta charset=\"utf-8\">")
                .contains("<camel-topology-diagram")
                .contains("src=\"route-topology\"")
                .contains("customElements.define")
                .doesNotContain("data:image/png;base64,");
    }

    @Test
    void testTopologyAsciiOutput() {
        System.setProperty("java.awt.headless", "true");
        DevConsole console = resolveConsole();
        String text = (String) console.call(DevConsole.MediaType.TEXT,
                Map.of(DiagramDevConsole.MODE, "topology", DiagramDevConsole.THEME, "ascii"));
        assertThat(text).isNotNull()
                .doesNotContain("<html>")
                .contains("myRoute");
    }

    @Test
    void testTopologyTextZoom() {
        DevConsole console = resolveConsole();
        String detailed = (String) console.call(DevConsole.MediaType.TEXT,
                Map.of(DiagramDevConsole.MODE, "topology", DiagramDevConsole.FORMAT, "unicode"));
        String bare = (String) console.call(DevConsole.MediaType.TEXT,
                Map.of(DiagramDevConsole.MODE, "topology", DiagramDevConsole.FORMAT, "unicode",
                        DiagramDevConsole.ZOOM, "bare"));

        // no boxes: a route is a mark and its name
        assertThat(detailed).contains("\u250c", "myRoute");
        assertThat(bare).contains("\u25cf myRoute", "\u25cf otherRoute").doesNotContain("\u250c");
        assertThat(bare.lines().count()).isLessThan(detailed.lines().count());
    }

    @Test
    void testTopologyJsonZoomFit() {
        DevConsole console = resolveConsole();
        JsonObject json = (JsonObject) console.call(DevConsole.MediaType.JSON,
                Map.of(DiagramDevConsole.MODE, "topology", DiagramDevConsole.THEME, "unicode",
                        DiagramDevConsole.ZOOM, "fit", DiagramDevConsole.ROWS, "3"));

        // no level fits three rows: bare, the least detail of a topology
        assertThat(json.getString("text")).contains("\u25cf myRoute").doesNotContain("\u250c");
    }

    @Test
    void testTopologyPngOutput() {
        System.setProperty("java.awt.headless", "true");
        DevConsole console = resolveConsole();
        String text = (String) console.call(DevConsole.MediaType.TEXT,
                Map.of(DiagramDevConsole.MODE, "topology", DiagramDevConsole.FORMAT, "png"));
        assertThat(text).isNotNull()
                .contains("<html>")
                .contains("data:image/png;base64,")
                .doesNotContain("<camel-topology-diagram");
    }

    @Test
    void testJsonOutput() {
        System.setProperty("java.awt.headless", "true");
        DevConsole console = resolveConsole();
        JsonObject json = (JsonObject) console.call(DevConsole.MediaType.JSON);
        assertThat(json).isNotNull()
                .containsKey("image");

        String image = json.getString("image");
        assertThat(image).isNotEmpty();
        byte[] decoded = Base64.getDecoder().decode(image);
        // PNG magic bytes
        assertThat(decoded[0] & 0xFF).isEqualTo(0x89);
        assertThat(decoded[1] & 0xFF).isEqualTo(0x50); // 'P'
        assertThat(decoded[2] & 0xFF).isEqualTo(0x4E); // 'N'
        assertThat(decoded[3] & 0xFF).isEqualTo(0x47); // 'G'
    }
}
