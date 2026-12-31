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

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.apache.camel.diagram.RouteDiagramRenderer.DiagramColors;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutEdge;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutNode;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyLayoutResult;
import org.apache.camel.diagram.TopologyLayoutEngine.TopologyNodeInfo;

/**
 * Renders topology diagrams as PNG images.
 */
public class TopologyImageRenderer {

    // the space on the left and on the right of the text in a box
    private static final int TEXT_PADDING = 10 * RouteDiagramLayoutEngine.SCALE;
    // the space above and below the text in a box, together
    private static final int TEXT_MARGIN = 8 * RouteDiagramLayoutEngine.SCALE;
    // the icon at the left in the box of an external system or a route for errors, and the space between it and the text
    private static final int ICON = 20 * RouteDiagramLayoutEngine.SCALE;
    private static final int ICON_GAP = 6 * RouteDiagramLayoutEngine.SCALE;
    private static final float ICON_STROKE_WIDTH = 1.4f * RouteDiagramLayoutEngine.SCALE;
    // a route has its id and where it consumes from, which are wrapped to two lines each
    private static final int MAX_LINES_OF_TWO = 2;

    private TopologyImageRenderer() {
    }

    public static BufferedImage renderImage(
            TopologyLayoutResult result, DiagramColors colors,
            int fontSize, int nodeWidth, boolean metrics, boolean showDescription) {
        return renderImage(result, colors, fontSize, nodeWidth, metrics, showDescription, null);
    }

    /** The height of a line of text, in layout units, for the font size. */
    public static int rowHeight(int fontSize) {
        return fontSize * RouteDiagramLayoutEngine.SCALE * 3 / 2;
    }

    /**
     * The height that the boxes need for their text, which is wrapped to the width of a box: for the
     * {@link TopologyLayoutEngine#TopologyLayoutEngine(int, int)} that lays out the diagram. All boxes have the same
     * height.
     */
    public static int nodeHeight(List<TopologyNodeInfo> nodes, int fontSize, int nodeWidth, boolean showDescription) {
        int scale = RouteDiagramLayoutEngine.SCALE;
        Graphics2D measure = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        try {
            Font font = new Font(Font.SANS_SERIF, Font.PLAIN, fontSize * scale);
            FontMetrics fm = measure.getFontMetrics(font);
            FontMetrics small = measure.getFontMetrics(smallFont(font));
            FontMetrics note = measure.getFontMetrics(noteFont(font));
            int lines = 1;
            for (TopologyNodeInfo node : nodes) {
                NodeText text = nodeText(node.routeId, node.description, node.from, node.fromScheme,
                        node.onError, isExternal(node.nodeType), showDescription, fm, small, note, nodeWidth * scale);
                lines = Math.max(lines, text.label().size() + text.from().size());
            }
            int height = lines * fm.getHeight() + TEXT_MARGIN;
            return Math.max(TopologyLayoutEngine.DEFAULT_NODE_HEIGHT, (height + scale - 1) / scale);
        } finally {
            measure.dispose();
        }
    }

    /**
     * The lines of text in a box: its label, and in a smaller font where the route consumes from, the protocol of an
     * external system, or the routes whose errors a route is for.
     */
    private record NodeText(List<String> label, List<String> from) {
    }

    private static NodeText nodeText(
            String routeId, String description, String from, String scheme, String onError, boolean external,
            boolean showDescription, FontMetrics fm, FontMetrics small, FontMetrics note, int nw) {
        boolean described = showDescription && description != null && !description.isBlank();
        // the text starts at the icon, so it needs less space on the right than text in the middle
        int width = nw - ICON - ICON_GAP + TEXT_PADDING / 2;
        if (external) {
            // the uri has the scheme, and a description does not
            List<String> protocol = described && scheme != null ? wrap(scheme, note, width, 1) : List.of();
            return new NodeText(wrap(described ? description : from, fm, width, RouteDiagramHelper.MAX_WRAP_LINES), protocol);
        } else if (onError != null) {
            return new NodeText(
                    wrap(described ? description : routeId, fm, width, RouteDiagramHelper.MAX_WRAP_LINES),
                    wrap(onError, note, width, 1));
        } else if (showDescription) {
            return new NodeText(
                    wrap(described ? description : routeId, fm, nw, RouteDiagramHelper.MAX_WRAP_LINES), List.of());
        } else {
            return new NodeText(
                    wrap(routeId, fm, nw, MAX_LINES_OF_TWO), wrap("(" + from + ")", small, nw, MAX_LINES_OF_TWO));
        }
    }

    /** The text wrapped to the width of a box, and cut with an ellipsis when it needs more lines. */
    private static List<String> wrap(String text, FontMetrics fm, int nw, int maxLines) {
        int width = nw - 2 * TEXT_PADDING;
        List<String> lines = new ArrayList<>();
        for (String line : RouteDiagramLayoutEngine.wrapLabel(fm, text != null ? text : "", width, maxLines)) {
            lines.add(RouteDiagramRenderer.fit(fm, line.strip(), width));
        }
        return lines;
    }

    private static Font smallFont(Font font) {
        return font.deriveFont((float) (font.getSize() * 0.85));
    }

    /** The font of the line below the label in a box with an icon, where there is less room for it. */
    private static Font noteFont(Font font) {
        return font.deriveFont((float) (font.getSize() * 0.75));
    }

    /**
     * Renders the diagram with its error handling in a frame below the routes, laid out by
     * {@link TopologyErrorFrame#layout} with the {@link #rowHeight(int)} of the font size and without lines; null draws
     * none.
     */
    public static BufferedImage renderImage(
            TopologyLayoutResult result, DiagramColors colors,
            int fontSize, int nodeWidth, boolean metrics, boolean showDescription, TopologyErrorFrame frame) {

        int scale = RouteDiagramLayoutEngine.SCALE;
        int width = result.totalWidth + RouteDiagramLayoutEngine.PADDING;
        int height = result.totalHeight + RouteDiagramLayoutEngine.PADDING;

        width = Math.max(width, nodeWidth * scale + RouteDiagramLayoutEngine.PADDING * 2);
        height = Math.max(height, 100 * scale);
        // a line can go around the boxes
        TopologyEdgeRouter router = new TopologyEdgeRouter(result.nodes, result.edges);
        int above = 0;
        for (List<int[]> line : router.lines().values()) {
            for (int[] corner : line) {
                above = Math.max(above, RouteDiagramLayoutEngine.PADDING / 4 - corner[1]);
                width = Math.max(width, corner[0] + RouteDiagramLayoutEngine.PADDING / 2);
                height = Math.max(height, corner[1] + RouteDiagramLayoutEngine.PADDING / 2);
            }
        }
        if (frame != null && frame.routeIds().isEmpty()) {
            frame = null;
        }
        height += above;

        Color bgColor = colors.getBg();

        int imageType = bgColor != null ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB;
        BufferedImage image = new BufferedImage(
                Math.min(width, 16384), Math.min(height, 16384), imageType);

        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        if (bgColor != null) {
            g.setColor(bgColor);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
        }
        g.translate(0, above);

        int fontSizeScaled = fontSize * scale;
        Font font = new Font(Font.SANS_SERIF, Font.PLAIN, fontSizeScaled);
        g.setFont(font);
        FontMetrics fm = g.getFontMetrics();

        int arc = 14 * scale;
        float strokeWidth = 1.5f * scale;
        int arrowSize = 6 * scale;
        int nw = nodeWidth * scale;

        if (frame != null) {
            drawErrorFrame(g, frame, colors, fm, image.getWidth(), result.totalHeight, arc, strokeWidth);
        }
        drawEdges(g, router, colors, strokeWidth, arrowSize);
        drawNodes(g, result, colors, font, fm, nw, arc, strokeWidth, metrics, showDescription);

        g.dispose();
        return image;
    }

    /** The frame of the error handling, dashed, from its top to the bottom of the diagram, with its title. */
    private static void drawErrorFrame(
            Graphics2D g, TopologyErrorFrame frame, DiagramColors colors, FontMetrics fm, int width, int bottom,
            int arc, float strokeWidth) {
        int pad = RouteDiagramLayoutEngine.PADDING / 2;
        float[] dash = { 8 * strokeWidth, 6 * strokeWidth };
        g.setStroke(new BasicStroke(strokeWidth, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, dash, 0f));
        g.setColor(colors.getArrow());
        g.drawRoundRect(pad, frame.topY(), width - 2 * pad, bottom - frame.topY(), arc, arc);
        g.setStroke(new BasicStroke(strokeWidth));
        // the title on the top border, with the background behind it
        String title = " " + TopologyErrorFrame.TITLE + " ";
        int titleX = pad + 2 * arc;
        int titleWidth = fm.stringWidth(title);
        if (colors.getBg() != null) {
            g.setColor(colors.getBg());
            g.fillRect(titleX, frame.topY() - fm.getAscent() / 2, titleWidth, fm.getAscent());
        }
        g.setColor(colors.getRouteLabel());
        g.drawString(title, titleX, frame.topY() + fm.getAscent() / 2 - fm.getDescent() / 2);
    }

    private static void drawEdges(
            Graphics2D g, TopologyEdgeRouter router, DiagramColors colors,
            float strokeWidth, int arrowSize) {

        // the ones between routes for errors last, over the others where they share their way
        List<Map.Entry<TopologyLayoutEdge, List<int[]>>> lines = new ArrayList<>(router.lines().entrySet());
        lines.sort(Comparator.comparing(l -> TopologyErrorFrame.isBetweenErrorRoutes(l.getKey())));
        for (Map.Entry<TopologyLayoutEdge, List<int[]>> entry : lines) {
            TopologyLayoutEdge edge = entry.getKey();
            List<int[]> line = entry.getValue();
            boolean isExternalEdge = isExternalNode(edge.from) || isExternalNode(edge.to);
            if (isExternalEdge) {
                float[] dash = { 8 * strokeWidth, 6 * strokeWidth };
                g.setStroke(new BasicStroke(strokeWidth, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, dash, 0f));
            } else {
                g.setStroke(new BasicStroke(strokeWidth));
            }
            g.setColor(TopologyErrorFrame.isBetweenErrorRoutes(edge) ? colors.getWarning() : colors.getArrow());

            for (int i = 1; i < line.size(); i++) {
                int[] a = line.get(i - 1);
                int[] b = line.get(i);
                // the last one ends in the arrow head
                g.drawLine(a[0], a[1], b[0], i == line.size() - 1 ? b[1] - arrowSize / 2 : b[1]);
            }

            // Arrow head, up when the route reads from the system
            int toCx = line.get(line.size() - 1)[0];
            int toTy = line.get(line.size() - 1)[1];
            g.setStroke(new BasicStroke(strokeWidth));
            int[] xPoints = { toCx - arrowSize, toCx + arrowSize, toCx };
            int base = edge.poll ? toTy : toTy - arrowSize;
            int[] yPoints = { base, base, edge.poll ? toTy - arrowSize : toTy };
            g.fillPolygon(xPoints, yPoints, 3);
        }
    }

    private static boolean isExternalNode(TopologyLayoutNode node) {
        return isExternal(node.nodeType);
    }

    private static boolean isExternal(String nodeType) {
        return nodeType != null && nodeType.startsWith("external");
    }

    private static void drawIcon(Graphics2D g, Shape icon, int x, int y) {
        double scale = (double) ICON / RouteDiagramIcons.GRID;
        AffineTransform at = AffineTransform.getTranslateInstance(x, y);
        at.scale(scale, scale);
        g.setStroke(new BasicStroke(ICON_STROKE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(at.createTransformedShape(icon));
    }

    private static void drawNodes(
            Graphics2D g, TopologyLayoutResult result, DiagramColors colors,
            Font font, FontMetrics fm, int nw,
            int arc, float strokeWidth, boolean metrics, boolean showDescription) {

        Font smallFont = smallFont(font);
        FontMetrics smallFm = g.getFontMetrics(smallFont);
        Font noteFont = noteFont(font);
        FontMetrics noteFm = g.getFontMetrics(noteFont);
        for (TopologyLayoutNode node : result.nodes) {
            Color nodeColor;
            if (isExternalNode(node)) {
                nodeColor = colors.getNodeExternal();
            } else if (node.onError != null) {
                nodeColor = colors.getWarningBg();
            } else if ("trigger".equals(node.nodeType)) {
                nodeColor = colors.getNodeFrom();
            } else {
                nodeColor = colors.getNodeDefault();
            }

            // Node box
            g.setColor(nodeColor);
            if (isExternalNode(node)) {
                float[] dash = { 6 * strokeWidth, 4 * strokeWidth };
                g.setStroke(
                        new BasicStroke(strokeWidth, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, dash, 0f));
            } else {
                g.setStroke(new BasicStroke(strokeWidth));
            }
            g.fillRoundRect(node.x, node.y, nw, node.height, arc, arc);

            g.setColor(node.onError != null || node.calledOnError ? colors.getWarning() : nodeColor.brighter());
            g.drawRoundRect(node.x, node.y, nw, node.height, arc, arc);
            g.setStroke(new BasicStroke(strokeWidth));

            // Text
            g.setColor(node.onError != null ? colors.getWarningText() : colors.getText());
            boolean external = isExternalNode(node);
            boolean hasIcon = external || node.onError != null;
            NodeText text = nodeText(node.routeId, node.description, node.from, node.fromScheme, node.onError, external,
                    showDescription, fm, smallFm, noteFm, nw);
            int textX = node.x + TEXT_PADDING + ICON + ICON_GAP;
            if (hasIcon) {
                Shape icon = external
                        ? RouteDiagramIcons.systemIcon(node.fromScheme) : RouteDiagramIcons.icon("alert-triangle");
                drawIcon(g, icon, node.x + TEXT_PADDING, node.y + (node.height - ICON) / 2);
                g.setStroke(new BasicStroke(strokeWidth));
            }
            int lineHeight = fm.getHeight();
            int lineCount = text.label().size() + text.from().size();
            int textY = node.y + (node.height - lineCount * lineHeight) / 2 + fm.getAscent();
            int lineY = textY;
            for (String line : text.label()) {
                g.drawString(line, hasIcon ? textX : node.x + (nw - fm.stringWidth(line)) / 2, lineY);
                lineY += lineHeight;
            }
            g.setFont(hasIcon ? noteFont : smallFont);
            for (String line : text.from()) {
                g.drawString(line, hasIcon ? textX : node.x + (nw - smallFm.stringWidth(line)) / 2, lineY);
                lineY += lineHeight;
            }
            g.setFont(font);

            // Metrics
            if (metrics && node.exchangesTotal > 0) {
                long ok = node.exchangesTotal - node.exchangesFailed;
                int metricsY = textY + Math.max(2, lineCount) * lineHeight;
                Font metricsFont = font.deriveFont((float) (font.getSize() * 0.75));
                g.setFont(metricsFont);
                if (ok > 0) {
                    g.setColor(new Color(0x43a047));
                    String okStr = String.valueOf(ok);
                    g.drawString(okStr, node.x + nw / 2 - g.getFontMetrics().stringWidth(okStr) - 4,
                            metricsY);
                }
                if (node.exchangesFailed > 0) {
                    g.setColor(new Color(0xe53935));
                    String failStr = String.valueOf(node.exchangesFailed);
                    g.drawString(failStr, node.x + nw / 2 + 4, metricsY);
                }
                g.setFont(font);
            }
        }
    }

}
