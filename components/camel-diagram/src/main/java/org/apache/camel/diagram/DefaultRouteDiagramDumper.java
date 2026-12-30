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

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.console.DevConsole;
import org.apache.camel.console.DevConsoleRegistry;
import org.apache.camel.diagram.TopologyErrorFrame.ErrorPath;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyEdgeInfo;
import org.apache.camel.spi.RouteDiagramDumper;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

@JdkService(RouteDiagramDumper.FACTORY)
public class DefaultRouteDiagramDumper extends ServiceSupport implements CamelContextAware, RouteDiagramDumper {

    private CamelContext camelContext;

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        System.setProperty("java.awt.headless", "true");
    }

    @Override
    public void dumpRoutesToFile(String filter, Theme theme, File file) throws IOException {
        dumpRoutesToFile(filter, theme, false, file);
    }

    @Override
    public void dumpRoutesToFile(String filter, Theme theme, boolean errors, File file) throws IOException {
        BufferedImage image = dumpRoutesAsImage(filter, theme, false, NodeLabelMode.CODE, 180, 12, errors);
        ImageIO.write(image, "png", file);
    }

    @Override
    public void dumpRoutesToFolder(String filter, Theme theme, File folder) throws IOException {
        dumpRoutesToFolder(filter, theme, false, folder);
    }

    @Override
    public void dumpRoutesToFolder(String filter, Theme theme, boolean errors, File folder) throws IOException {
        // use dev-console to render the route structure in json format which the diagram render expects
        DevConsole dc = getCamelContext().getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("route-structure");
        JsonObject root = (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of("filter", filter));

        // group by source filename / routeId
        Set<String> groups = new LinkedHashSet<>();
        JsonArray arr = root.getJsonArray("routes");
        for (int i = 0; i < arr.size(); i++) {
            JsonObject jo = arr.getJsonObject(i);
            String id = jo.getString("routeId");
            String source = jo.getString("source");
            if (source != null) {
                // favor source over route id
                id = LoggerHelper.sourceNameOnly(source);
            }
            groups.add(id);
        }

        // render by groups
        List<ErrorPath> paths = errors ? errorPaths() : List.of();
        for (String group : groups) {
            // do not include scheme in filter
            filter = LoggerHelper.stripScheme(group);
            root = (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of("filter", filter));
            var routes = RouteDiagramHelper.parseRoutes(root);

            BufferedImage image = renderImage(routes, theme.name(), 12, 180, "CODE", false, errors, paths, Zoom.DETAILED, 0);
            folder.mkdirs();
            String name = RouteDiagramHelper.extractSourceName(group);
            File f = new File(folder, name + ".png");
            ImageIO.write(image, "png", f);
        }
    }

    @Override
    public BufferedImage dumpRoutesAsImage(
            String filter, Theme theme, boolean metrics, NodeLabelMode nodeLabel, int nodeWidth, int fontSize) {
        return dumpRoutesAsImage(filter, theme, metrics, nodeLabel, nodeWidth, fontSize, false);
    }

    @Override
    public BufferedImage dumpRoutesAsImage(
            String filter, Theme theme, boolean metrics, NodeLabelMode nodeLabel, int nodeWidth, int fontSize,
            boolean errors) {
        return dumpRoutesAsImage(filter, theme, metrics, nodeLabel, nodeWidth, fontSize, errors, Zoom.DETAILED, 0);
    }

    @Override
    public BufferedImage dumpRoutesAsImage(
            String filter, Theme theme, boolean metrics, NodeLabelMode nodeLabel, int nodeWidth, int fontSize,
            boolean errors, Zoom zoom, int height) {
        // use dev-console to render the route structure in json format which the diagram render expects
        DevConsole dc = getCamelContext().getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("route-structure");
        JsonObject root
                = (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of("filter", filter, "metric", String.valueOf(metrics)));
        var routes = RouteDiagramHelper.parseRoutes(root);
        return renderImage(routes, theme.name(), fontSize, nodeWidth, nodeLabel.name(), metrics, errors,
                errors ? errorPaths() : List.of(), zoom, height);
    }

    @Override
    public String dumpRoutesAsAsciiArt(
            String filter, RouteDiagramDumper.NodeLabelMode nodeLabel, int nodeWidth, boolean unicode) {
        return dumpRoutesAsAsciiArt(filter, nodeLabel, nodeWidth, unicode, false);
    }

    @Override
    public String dumpRoutesAsAsciiArt(
            String filter, RouteDiagramDumper.NodeLabelMode nodeLabel, int nodeWidth, boolean unicode, boolean errors) {
        return dumpRoutesAsAsciiArt(filter, nodeLabel, nodeWidth, unicode, errors, Zoom.DETAILED, 0);
    }

    @Override
    public String dumpRoutesAsAsciiArt(
            String filter, RouteDiagramDumper.NodeLabelMode nodeLabel, int nodeWidth, boolean unicode, boolean errors,
            Zoom zoom, int rows) {
        DevConsole dc = getCamelContext().getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("route-structure");
        JsonObject root = (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of("filter", filter));
        var routes = RouteDiagramHelper.parseRoutes(root);
        return new RouteDiagramText(
                nodeWidth, RouteDiagramLayoutEngine.DEFAULT_FONT_SIZE,
                RouteDiagramLayoutEngine.NodeLabelMode.valueOf(nodeLabel.name()))
                .unicode(unicode)
                .errors(errors, errors ? errorPaths() : List.of())
                .zoom(zoom != null ? zoom.name() : null, rows)
                .render(routes, false);
    }

    /** The error paths of the route topology, for the lines in the error frames. */
    private List<ErrorPath> errorPaths() {
        JsonObject root = routeTopology(false);
        if (root == null) {
            return List.of();
        }
        return TopologyErrorFrame.paths(errorEdges(root));
    }

    private static List<TopologyEdgeInfo> errorEdges(JsonObject root) {
        return TopologyHelper.parseEdges(root, true).stream().filter(TopologyEdgeInfo::isErrorPath).toList();
    }

    private JsonObject routeTopology(boolean external) {
        DevConsole dc = getCamelContext().getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("route-topology");
        if (dc == null) {
            return null;
        }
        return (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of("external", String.valueOf(external)));
    }

    @Override
    public String imageToBase64(BufferedImage image) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", baos);
        baos.flush();
        try {
            byte[] imageBytes = baos.toByteArray();
            return Base64.getEncoder().encodeToString(imageBytes);
        } finally {
            IOHelper.close(baos);
        }
    }

    private static BufferedImage renderImage(
            List<RouteDiagramLayoutEngine.RouteInfo> routes, String theme, int fontSize, int nodeWidth,
            String nodeLabel, boolean metrics, boolean errors, List<ErrorPath> paths, Zoom zoom, int height) {
        if (theme == null) {
            theme = "transparent";
        }
        RouteDiagramRenderer.DiagramColors colors = RouteDiagramRenderer.DiagramColors.parse(theme.toLowerCase());
        return new RouteDiagramImage(
                nodeWidth, fontSize, RouteDiagramLayoutEngine.NodeLabelMode.valueOf(nodeLabel.toUpperCase()))
                .metrics(metrics)
                .errors(errors, paths)
                .zoom(zoom != null ? zoom.name() : null, height)
                .render(routes, colors);
    }

    @Override
    public void dumpTopologyToFolder(Theme theme, boolean external, File folder) throws IOException {
        dumpTopologyToFolder(theme, external, false, folder);
    }

    @Override
    public void dumpTopologyToFolder(Theme theme, boolean external, boolean errors, File folder) throws IOException {
        BufferedImage image = dumpTopologyAsImage(theme, false, 180, 12, external, errors);
        if (image != null) {
            folder.mkdirs();
            String name = camelContext.getName();
            if (name == null || name.isBlank()) {
                name = "camel";
            }
            File f = new File(folder, name + "-topology.png");
            ImageIO.write(image, "png", f);
        }
    }

    @Override
    public String dumpTopologyAsAsciiArt(int nodeWidth, boolean unicode, boolean external) {
        return dumpTopologyAsAsciiArt(nodeWidth, unicode, external, false);
    }

    @Override
    public String dumpTopologyAsAsciiArt(int nodeWidth, boolean unicode, boolean external, boolean errors) {
        return dumpTopologyAsAsciiArt(nodeWidth, unicode, external, errors, Zoom.DETAILED, 0);
    }

    @Override
    public String dumpTopologyAsAsciiArt(
            int nodeWidth, boolean unicode, boolean external, boolean errors, Zoom zoom, int rows) {
        JsonObject root = routeTopology(external);
        if (root == null) {
            return "";
        }

        var nodes = TopologyHelper.parseNodes(root);
        var edges = TopologyHelper.parseEdges(root);
        if (external) {
            TopologyHelper.addExternalEndpoints(nodes, edges, root);
            TopologyHelper.expandExternalEdges(nodes, edges);
        }

        return new TopologyText(nodeWidth)
                .unicode(unicode)
                .errors(errors, errorEdges(root))
                .zoom(zoom != null ? zoom.name() : null, rows)
                .render(nodes, edges, true);
    }

    @Override
    public BufferedImage dumpTopologyAsImage(Theme theme, boolean metrics, int nodeWidth, int fontSize, boolean external) {
        return dumpTopologyAsImage(theme, metrics, nodeWidth, fontSize, external, false);
    }

    @Override
    public BufferedImage dumpTopologyAsImage(
            Theme theme, boolean metrics, int nodeWidth, int fontSize, boolean external, boolean errors) {
        JsonObject root = routeTopology(external);
        if (root == null) {
            return null;
        }

        var nodes = TopologyHelper.parseNodes(root);
        var edges = TopologyHelper.parseEdges(root);
        if (external) {
            TopologyHelper.addExternalEndpoints(nodes, edges, root);
            TopologyHelper.expandExternalEdges(nodes, edges);
        }

        // Enrich with metrics from route-structure console
        if (metrics) {
            DevConsole structureDc = getCamelContext().getCamelContextExtension()
                    .getContextPlugin(DevConsoleRegistry.class)
                    .resolveById("route-structure");
            if (structureDc != null) {
                JsonObject structureJson = (JsonObject) structureDc.call(
                        DevConsole.MediaType.JSON, Map.of("filter", "*", "metric", "true"));
                TopologyHelper.enrichWithMetrics(nodes, structureJson);
            }
        }

        TopologyErrorFrame.mark(nodes, edges, errorEdges(root), false);
        TopologyLayoutEngine engine = new TopologyLayoutEngine(
                nodeWidth, TopologyImageRenderer.nodeHeight(nodes, fontSize, nodeWidth, false));
        TopologyLayoutEngine.TopologyLayoutResult result;
        TopologyErrorFrame frame = null;
        if (errors) {
            TopologyErrorFrame.Placed placed = TopologyErrorFrame.layout(
                    engine, nodes, edges, errorEdges(root), TopologyImageRenderer.rowHeight(fontSize), false);
            result = placed.layout();
            frame = placed.frame();
        } else {
            result = engine.layout(nodes, edges);
        }

        // Render as image
        String themeStr = theme != null ? theme.name() : "dark";
        RouteDiagramRenderer.DiagramColors colors = RouteDiagramRenderer.DiagramColors.parse(themeStr.toLowerCase());
        return TopologyImageRenderer.renderImage(result, colors, fontSize, nodeWidth, metrics, false, frame);
    }

}
