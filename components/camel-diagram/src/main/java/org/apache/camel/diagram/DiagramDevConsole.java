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
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RouteDiagramDumper;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "route-diagram", group = "camel", displayName = "Route Diagram",
            description = "Draws the routes, or the route topology, as an interactive HTML page, a PNG image, or ASCII or Unicode text")
public class DiagramDevConsole extends AbstractDevConsole {

    public record Response(
            @Metadata(description = "The rendered ASCII/Unicode art diagram (only present for a text theme)") String text,
            @Metadata(description = "The rendered diagram as a base64-encoded PNG image (only present for a non-text theme)") String image) {
    }

    /**
     * Filters the routes matching by route id, route uri, and source location
     */
    @Metadata(label = "query", description = "Filters the routes matching by route id, route uri, and source location",
              defaultValue = "*", javaType = "java.lang.String")
    public static final String FILTER = "filter";

    /**
     * The theme: dark, light, colorful or transparent for an image, ascii or unicode for text. In the JSON output ascii
     * and unicode give text, the others a PNG image
     */
    @Metadata(label = "query",
              description = "The theme: dark, light, colorful or transparent for an image, ascii or unicode for text. In the JSON output ascii and unicode give text, the others a PNG image",
              defaultValue = "transparent", javaType = "java.lang.String",
              enums = "dark,light,colorful,transparent,ascii,unicode")
    public static final String THEME = "theme";

    /**
     * The font size of a PNG image
     */
    @Metadata(label = "query", description = "The font size of a PNG image", defaultValue = "12",
              javaType = "java.lang.Integer")
    public static final String FONT_SIZE = "fontSize";

    /**
     * The node width in pixels
     */
    @Metadata(label = "query", description = "The node width in pixels", defaultValue = "180",
              javaType = "java.lang.Integer")
    public static final String NODE_WIDTH = "nodeWidth";

    /**
     * What the nodes of a route diagram show: code (the step as written in the DSL), description (the description of
     * the step, or its code when it has none) or both. Not used in topology mode or in the html format
     */
    @Metadata(label = "query",
              description = "What the nodes of a route diagram show: code (the step as written in the DSL), description (the description of the step, or its code when it has none) or both. Not used in topology mode or in the html format",
              defaultValue = "code",
              javaType = "java.lang.String", enums = "code,description,both")
    public static final String NODE_LABEL = "nodeLabel";

    /**
     * Whether to include live metric counters
     */
    @Metadata(label = "query", description = "Whether to include live metric counters", defaultValue = "true",
              javaType = "java.lang.Boolean")
    public static final String METRIC = "metric";

    /**
     * Whether the html and png output reloads every 5 seconds
     */
    @Metadata(label = "query", description = "Whether the html and png output reloads every 5 seconds",
              defaultValue = "true",
              javaType = "java.lang.Boolean")
    public static final String AUTO_REFRESH = "autoRefresh";

    /**
     * What to draw: route (the steps of each route) or topology (the routes and how they connect)
     */
    @Metadata(label = "query",
              description = "What to draw: route (the steps of each route) or topology (the routes and how they connect)",
              defaultValue = "route",
              javaType = "java.lang.String", enums = "route,topology")
    public static final String MODE = "mode";

    /**
     * The output format: html (interactive web component), png (inline image), text or ascii (ASCII art), unicode
     * (box-drawing characters). The JSON output uses the theme instead
     */
    @Metadata(label = "query",
              description = "The output format: html (interactive web component), png (inline image), text or ascii (ASCII art), unicode (box-drawing characters). The JSON output uses the theme instead",
              defaultValue = "html", javaType = "java.lang.String", enums = "html,png,text,ascii,unicode")
    public static final String FORMAT = "format";

    /**
     * Whether to include external systems (kafka, http, etc.) in topology mode
     */
    @Metadata(label = "query", description = "Whether to include external systems (kafka, http, etc.) in topology mode",
              defaultValue = "true", javaType = "java.lang.Boolean")
    public static final String EXTERNAL = "external";

    /**
     * Whether to draw the error handling. In route mode the onException clauses of each route are drawn in a frame
     * below its steps, with where its failures go (otherwise only the steps of the route are drawn). In topology mode
     * the routes reached only on error are drawn in a frame below the other routes.
     */
    @Metadata(label = "query",
              description = "Whether to draw the error handling. In route mode the onException clauses of each route are drawn in a frame below its steps, with where its failures go (otherwise only the steps of the route are drawn). In topology mode the routes reached only on error are drawn in a frame below the other routes.",
              defaultValue = "false", javaType = "java.lang.Boolean")
    public static final String ERRORS = "errors";

    /**
     * How much room a step of a route diagram takes: detailed (a box or card per step, with the detail below the
     * title), compact (a box or card with one line of text), bare (no boxes, each step a mark and its text on one row),
     * overview (each step a cell, to see the shape of a large route) or fit (the most detailed level in which a text
     * route fits the rows, or the image fits the height). In topology mode a route of a text topology is a box
     * (detailed), a box of one line (compact) or a mark and its name (bare, and overview is drawn as bare), and fit
     * picks the most detailed level in which the topology fits the rows; a topology image is always detailed
     */
    @Metadata(label = "query",
              description = "How much room a step of a route diagram takes: detailed (a box or card per step, with the detail below the title), compact (a box or card with one line of text), bare (no boxes, each step a mark and its text on one row), overview (each step a cell, to see the shape of a large route) or fit (the most detailed level in which a text route fits the rows, or the image fits the height). In topology mode a route of a text topology is a box (detailed), a box of one line (compact) or a mark and its name (bare, and overview is drawn as bare), and fit picks the most detailed level in which the topology fits the rows; a topology image is always detailed",
              defaultValue = "detailed", javaType = "java.lang.String", enums = "detailed,compact,bare,overview,fit")
    public static final String ZOOM = "zoom";

    /**
     * The rows each route (in topology mode, the topology) should fit in, with zoom fit
     */
    @Metadata(label = "query",
              description = "The rows each route (in topology mode, the topology) should fit in, with zoom fit",
              defaultValue = "40",
              javaType = "java.lang.Integer")
    public static final String ROWS = "rows";

    /**
     * The tallest the image may be in pixels, with zoom fit. 0 is the largest image that can be drawn
     */
    @Metadata(label = "query",
              description = "The tallest the image may be in pixels, with zoom fit. 0 is the largest image that can be drawn",
              defaultValue = "0", javaType = "java.lang.Integer")
    public static final String HEIGHT = "height";

    public DiagramDevConsole() {
        super("camel", "route-diagram", "Route Diagram",
              "Draws the routes, or the route topology, as an interactive HTML page, a PNG image, or ASCII or Unicode text");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        final StringJoiner sj = new StringJoiner("\n");

        String mode = optionString(options, MODE);
        if (mode == null) {
            mode = "route";
        }
        String filter = optionString(options, FILTER);
        if (filter == null) {
            filter = "*";
        }
        String theme = optionString(options, THEME);
        if (theme == null) {
            theme = RouteDiagramDumper.Theme.TRANSPARENT.name();
        }
        int fontSize = optionInt(options, FONT_SIZE, RouteDiagramLayoutEngine.DEFAULT_FONT_SIZE);
        int nodeWidth = optionInt(options, NODE_WIDTH, RouteDiagramLayoutEngine.DEFAULT_BOX_WIDTH);
        String nodeLabel = optionString(options, NODE_LABEL);
        if (nodeLabel == null) {
            nodeLabel = RouteDiagramDumper.NodeLabelMode.CODE.name();
        }
        boolean metric = optionBoolean(options, METRIC, true);
        boolean refresh = optionBoolean(options, AUTO_REFRESH, true);
        String format = optionString(options, FORMAT);
        if (format == null) {
            format = "html";
        }
        boolean external = optionBoolean(options, EXTERNAL, true);
        boolean errors = optionBoolean(options, ERRORS, false);

        try {
            RouteDiagramDumper dumper = PluginHelper.getRouteDiagramDumper(getCamelContext());
            boolean textFormat = isTextFormat(format);
            if ("topology".equalsIgnoreCase(mode)) {
                sj.add(doCallTopologyText(dumper, theme, nodeWidth, metric, fontSize, refresh, format, external, errors,
                        zoom(options), optionInt(options, ROWS, 0)));
            } else if (isTextTheme(theme) || textFormat) {
                boolean unicode = isUnicodeTheme(theme) || "unicode".equalsIgnoreCase(format);
                String text = dumper.dumpRoutesAsAsciiArt(filter,
                        RouteDiagramDumper.NodeLabelMode.valueOf(nodeLabel.toUpperCase(Locale.ROOT)),
                        nodeWidth, unicode, errors, zoom(options), optionInt(options, ROWS, 0));
                sj.add(text);
            } else if ("png".equalsIgnoreCase(format)) {
                BufferedImage image = dumper.dumpRoutesAsImage(filter,
                        RouteDiagramDumper.Theme.valueOf(theme.toUpperCase(Locale.ROOT)),
                        metric, RouteDiagramDumper.NodeLabelMode.valueOf(nodeLabel.toUpperCase(Locale.ROOT)), nodeWidth,
                        fontSize,
                        errors, zoom(options), optionInt(options, HEIGHT, 0));
                String base64 = dumper.imageToBase64(image);
                String html = String.format(
                        """
                                  <body>
                                    <img src="data:image/png;base64,%s" alt="Route Diagram">
                                  </body>
                                """,
                        base64);
                if (refresh) {
                    html = """
                            <head><meta http-equiv="refresh" content="5"></head>
                            %s""".formatted(html);
                }
                html = "<html>\n" + html + "</html>\n";
                sj.add(html);
            } else {
                sj.add(buildRouteWebComponentHtml(filter, metric, refresh, errors));
            }
        } catch (Exception e) {
            // ignore
        }

        return sj.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String mode = optionString(options, MODE);
        if (mode == null) {
            mode = "route";
        }
        String filter = optionString(options, FILTER);
        if (filter == null) {
            filter = "*";
        }
        String theme = optionString(options, THEME);
        if (theme == null) {
            theme = RouteDiagramDumper.Theme.TRANSPARENT.name();
        }
        int fontSize = optionInt(options, FONT_SIZE, RouteDiagramLayoutEngine.DEFAULT_FONT_SIZE);
        int nodeWidth = optionInt(options, NODE_WIDTH, RouteDiagramLayoutEngine.DEFAULT_BOX_WIDTH);
        String nodeLabel = optionString(options, NODE_LABEL);
        if (nodeLabel == null) {
            nodeLabel = RouteDiagramDumper.NodeLabelMode.CODE.name();
        }
        boolean metric = optionBoolean(options, METRIC, true);
        boolean external = optionBoolean(options, EXTERNAL, true);
        boolean errors = optionBoolean(options, ERRORS, false);

        String text = null;
        String image = null;
        try {
            RouteDiagramDumper dumper = PluginHelper.getRouteDiagramDumper(getCamelContext());
            if ("topology".equalsIgnoreCase(mode)) {
                return doCallTopologyJson(dumper, theme, nodeWidth, metric, fontSize, external, errors, zoom(options),
                        optionInt(options, ROWS, 0));
            } else if (isTextTheme(theme)) {
                text = dumper.dumpRoutesAsAsciiArt(filter,
                        RouteDiagramDumper.NodeLabelMode.valueOf(nodeLabel.toUpperCase(Locale.ROOT)),
                        nodeWidth, isUnicodeTheme(theme), errors, zoom(options), optionInt(options, ROWS, 0));
            } else {
                BufferedImage bufferedImage = dumper.dumpRoutesAsImage(filter,
                        RouteDiagramDumper.Theme.valueOf(theme.toUpperCase(Locale.ROOT)),
                        metric, RouteDiagramDumper.NodeLabelMode.valueOf(nodeLabel.toUpperCase(Locale.ROOT)), nodeWidth,
                        fontSize,
                        errors, zoom(options), optionInt(options, HEIGHT, 0));
                image = dumper.imageToBase64(bufferedImage);
            }
        } catch (Exception e) {
            // ignore
        }

        return JsonRecordSupport.toJsonObject(new Response(text, image));
    }

    /** The zoom of a route diagram: detailed when not given, or not one of the levels. */
    private RouteDiagramDumper.Zoom zoom(Map<String, Object> options) {
        String zoom = optionString(options, ZOOM);
        if (zoom != null) {
            for (RouteDiagramDumper.Zoom z : RouteDiagramDumper.Zoom.values()) {
                if (z.name().equalsIgnoreCase(zoom.trim())) {
                    return z;
                }
            }
        }
        return RouteDiagramDumper.Zoom.DETAILED;
    }

    private String doCallTopologyText(
            RouteDiagramDumper dumper, String theme, int nodeWidth,
            boolean metric, int fontSize, boolean refresh, String format, boolean external, boolean errors,
            RouteDiagramDumper.Zoom zoom, int rows)
            throws Exception {
        boolean textFormat = isTextFormat(format);
        if (isTextTheme(theme) || textFormat) {
            boolean unicode = isUnicodeTheme(theme) || "unicode".equalsIgnoreCase(format);
            return dumper.dumpTopologyAsAsciiArt(nodeWidth, unicode, external, errors, zoom, rows);
        } else if ("png".equalsIgnoreCase(format)) {
            BufferedImage image = dumper.dumpTopologyAsImage(
                    RouteDiagramDumper.Theme.valueOf(theme.toUpperCase(Locale.ROOT)), metric, nodeWidth, fontSize, external,
                    errors);
            if (image == null) {
                return "";
            }
            String base64 = dumper.imageToBase64(image);
            String html = String.format(
                    """
                              <body>
                                <img src="data:image/png;base64,%s" alt="Route Topology">
                              </body>
                            """,
                    base64);
            if (refresh) {
                html = "<head><meta http-equiv=\"refresh\" content=\"5\"></head>\n" + html;
            }
            return "<html>\n" + html + "</html>\n";
        } else {
            return buildTopologyWebComponentHtml(metric, refresh, external, errors);
        }
    }

    private Map<String, Object> doCallTopologyJson(
            RouteDiagramDumper dumper, String theme, int nodeWidth,
            boolean metric, int fontSize, boolean external, boolean errors, RouteDiagramDumper.Zoom zoom, int rows)
            throws Exception {
        String text = null;
        String image = null;
        if (isTextTheme(theme)) {
            text = dumper.dumpTopologyAsAsciiArt(nodeWidth, isUnicodeTheme(theme), external, errors, zoom, rows);
        } else {
            BufferedImage bufferedImage = dumper.dumpTopologyAsImage(
                    RouteDiagramDumper.Theme.valueOf(theme.toUpperCase(Locale.ROOT)), metric, nodeWidth, fontSize, external,
                    errors);
            if (bufferedImage != null) {
                image = dumper.imageToBase64(bufferedImage);
            }
        }
        return JsonRecordSupport.toJsonObject(new Response(text, image));
    }

    private static final String WEB_COMPONENT_JS = loadWebComponentJs("camel-route-diagram.js");
    private static final String TOPOLOGY_WEB_COMPONENT_JS = loadWebComponentJs("camel-topology-diagram.js");

    private static String buildTopologyWebComponentHtml(boolean metric, boolean refresh, boolean external, boolean errors) {
        String metricAttr = metric ? "" : " metric=\"false\"";
        String refreshAttr = refresh ? " refresh=\"5000\"" : "";
        String externalAttr = external ? "" : " external=\"false\"";
        String errorsAttr = errors ? " errors=\"true\"" : "";
        return """
                <html>
                  <head>
                    <meta charset="utf-8">
                    <script type="module">
                %s
                    </script>
                  </head>
                  <body>
                %s  </body>
                </html>
                """.formatted(
                TOPOLOGY_WEB_COMPONENT_JS, String.format(
                        """
                                    <camel-topology-diagram src="route-topology"%s%s%s%s></camel-topology-diagram>%n\
                                """,
                        metricAttr, refreshAttr, externalAttr, errorsAttr));
    }

    private static String buildRouteWebComponentHtml(String filter, boolean metric, boolean refresh, boolean errors) {
        String f = filter == null ? "*" : filter;
        String metricAttr = metric ? "" : " metric=\"false\"";
        String refreshAttr = refresh ? " refresh=\"5000\"" : "";
        // the lines of the error frames come from the route topology, a sibling console
        String errorsAttr = errors ? " errors=\"true\" topology=\"route-topology\"" : "";
        // inline the web component script: static resource serving is not available when only the developer
        // console is enabled (camel run --console). route-structure is a sibling console on the same origin.
        return """
                <html>
                  <head>
                    <meta charset="utf-8">
                    <script type="module">
                %s
                    </script>
                  </head>
                  <body>
                %s  </body>
                </html>
                """.formatted(
                WEB_COMPONENT_JS, String.format(
                        "    <camel-route-diagram src=\"route-structure\" filter=\"%s\"%s%s%s></camel-route-diagram>%n",
                        escapeAttr(f), metricAttr, refreshAttr, errorsAttr));
    }

    private static String loadWebComponentJs(String filename) {
        try (InputStream is = DiagramDevConsole.class.getResourceAsStream(
                "/META-INF/resources/camel/diagram/" + filename)) {
            return is != null ? new String(is.readAllBytes(), StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return "";
        }
    }

    private static String escapeAttr(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static boolean isTextTheme(String theme) {
        return "ascii".equalsIgnoreCase(theme) || "unicode".equalsIgnoreCase(theme);
    }

    private static boolean isUnicodeTheme(String theme) {
        return "unicode".equalsIgnoreCase(theme);
    }

    private static boolean isTextFormat(String format) {
        return "text".equalsIgnoreCase(format) || "ascii".equalsIgnoreCase(format) || "unicode".equalsIgnoreCase(format);
    }

}
