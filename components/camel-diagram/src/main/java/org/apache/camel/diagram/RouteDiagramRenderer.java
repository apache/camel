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

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.diagram.RouteDiagramLayoutEngine.Bounds;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.LayoutNode;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.LayoutRoute;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.RouteInfo;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.TreeNode;
import org.jline.utils.Colors;

import static org.apache.camel.diagram.RouteDiagramLayoutEngine.BRANCH_CHILD_TYPES;
import static org.apache.camel.diagram.RouteDiagramLayoutEngine.PADDING;
import static org.apache.camel.diagram.RouteDiagramLayoutEngine.SCALE;
import static org.apache.camel.diagram.RouteDiagramLayoutEngine.SCOPE_BOX_PAD;
import static org.apache.camel.diagram.RouteDiagramLayoutEngine.V_GAP;

/**
 * Renders route diagrams as PNG images or text-based tree representations.
 */
public class RouteDiagramRenderer {

    private static final int ARC = 14 * SCALE;
    private static final int ARROW_SIZE = 6 * SCALE;
    private static final float STROKE_WIDTH = 1.5f * SCALE;
    private static final float BORDER_STROKE_WIDTH = 1.0f * SCALE;
    private static final int LABEL_TEXT_BASELINE = 14 * SCALE;
    public static final int MAX_IMAGE_DIMENSION = 16384;

    private static final float HIGHLIGHT_STROKE_WIDTH = 3.0f * SCALE;
    private static final Color HIGHLIGHT_SUCCESS_COLOR = new Color(0x43a047);
    private static final Color HIGHLIGHT_FAIL_COLOR = new Color(0xe53935);

    private static final float[] DASH_PATTERN = { 10f, 5f }; // 10 pixels on, 5 pixels off
    private static final Stroke DASHED_STROKE = new BasicStroke(
            STROKE_WIDTH,            // line width
            BasicStroke.CAP_BUTT,    // end cap style
            BasicStroke.JOIN_BEVEL,  // join style
            0f,                      // miter limit (not used for bevel)
            DASH_PATTERN,            // dash pattern array
            0f                       // dash phase (offset)
    );

    private final int nodeWidth;
    private final int fontSizeNode;
    private final int fontSizeLabel;
    private final boolean metrics;
    private RouteDensity density = RouteDensity.DETAILED;
    // of the route being drawn: the space between two steps, and whether a step has a mark for its body types
    private int gap = V_GAP;
    private boolean bodyMarks;

    // the steps are cards (card, cardBorder, cardText for the kind, cardDetail for the detail) with an icon in a
    // circle of the color of the kind of step (from, to, eip, ...); text is the text in the nodes of the topology;
    // warning, warningBg and warningText are the colors of the body types of a step reached with more than one kind,
    // and of the problems of a step; badgeText is the mark in the warning circle of a problem
    private static final String DARK_COLORS
            = "bg=#0d1117:text=#f0f6fc:arrow=#656c76:label=#d1d7e0:from=#238636:to=#1f6feb:eip=#8957e5"
              + ":choice=#d29922:default=#3d444d:transform=#1b7c83:processor=#bf4b8a"
              + ":card=#151b23:cardBorder=#3d444d:cardText=#f0f6fc:cardDetail=#9198a1"
              + ":warning=#d29922:warningBg=#272115:warningText=#e3b341:badgeText=#1f2328";
    private static final String LIGHT_COLORS
            = "bg=#f6f8fa:text=#f0f6fc:arrow=#59636e:label=#1f2328:from=#238636:to=#1f6feb:eip=#8957e5"
              + ":choice=#d29922:default=#3d444d:transform=#1b7c83:processor=#bf4b8a"
              + ":card=#ffffff:cardBorder=#d0d7de:cardText=#1f2328:cardDetail=#59636e"
              + ":warning=#d4a72c:warningBg=#fff8c5:warningText=#7d4e00:badgeText=#1f2328";
    // white cards, readable on any background
    private static final String TRANSPARENT_COLORS
            = "bg=:text=#f0f6fc:arrow=#656c76:label=#d1d7e0:from=#238636:to=#1f6feb:eip=#8957e5"
              + ":choice=#d29922:default=#3d444d:transform=#1b7c83:processor=#bf4b8a"
              + ":card=#ffffff:cardBorder=#d0d7de:cardText=#1f2328:cardDetail=#59636e"
              + ":warning=#d4a72c:warningBg=#fff8c5:warningText=#7d4e00:badgeText=#1f2328";

    // for documentation: the cards and the blocks are tinted with the color of the kind of step
    private static final String COLORFUL_COLORS
            = "bg=#ffffff:text=#ffffff:arrow=#6b7280:label=#211c17:from=#1a8f4c:to=#1769e0:eip=#7c3aed"
              + ":choice=#c2620a:default=#475569:transform=#0e7f84:processor=#c42d7c"
              + ":card=#ffffff:cardBorder=#d0d7de:cardText=#211c17:cardDetail=#3f4753:tint=12"
              + ":warning=#d4a72c:warningBg=#fff8c5:warningText=#7d4e00:badgeText=#1f2328";

    private static final Map<String, String> COLOR_PRESETS = Map.of(
            "dark", DARK_COLORS,
            "colorful", COLORFUL_COLORS,
            "light", LIGHT_COLORS,
            "transparent", TRANSPARENT_COLORS);

    /** The size of the icon inside its circle on a card. */
    private static final int CARD_ICON_GLYPH = 14 * SCALE;
    private static final float CARD_ICON_STROKE_WIDTH = 1.4f * SCALE;
    private static final int ENDPOINT_ICON = 15 * SCALE;
    private static final Color CARD_SHADOW = new Color(0, 0, 0, 22);
    private static final Color CARD_SHADOW_SOFT = new Color(0, 0, 0, 10);

    public RouteDiagramRenderer() {
        this(RouteDiagramLayoutEngine.DEFAULT_BOX_WIDTH * SCALE, RouteDiagramLayoutEngine.DEFAULT_FONT_SIZE * SCALE,
             false);
    }

    public RouteDiagramRenderer(int nodeWidth, int fontSizeScaled, boolean metrics) {
        this.nodeWidth = nodeWidth;
        this.fontSizeNode = fontSizeScaled;
        this.fontSizeLabel = fontSizeScaled + SCALE;
        this.metrics = metrics;
    }

    /**
     * How much room a step takes, as in the diagram of the Camel CLI: the routes must have been laid out by an engine
     * with the same density ({@link RouteDiagramLayoutEngine#setDensity}), and its node width.
     * <ul>
     * <li>detailed: a card with the title and the detail below it</li>
     * <li>compact: a card of one line, with a smaller icon</li>
     * <li>bare: no card, a mark of the color of the kind of step and the text on one row</li>
     * <li>overview: a cell of the color of the kind of step, to see the shape of a large route</li>
     * </ul>
     */
    public RouteDiagramRenderer withDensity(RouteDensity density) {
        this.density = density != null ? density : RouteDensity.DETAILED;
        return this;
    }

    /**
     * @param      nodeTextPadding not used: the text of a card starts after its icon
     *                             ({@link RouteDiagramLayoutEngine#CARD_TEXT_INSET})
     * @deprecated                 use {@link #RouteDiagramRenderer(int, int, boolean)}
     */
    @Deprecated(since = "4.24.0")
    public RouteDiagramRenderer(int nodeWidth, int fontSizeScaled, int nodeTextPadding, boolean metrics) {
        this(nodeWidth, fontSizeScaled, metrics);
    }

    public static class DiagramColors {
        private Color bg;
        private Color text;
        private Color arrow;
        private Color counter;
        private Color counterFail;
        private Color routeLabel;
        private Color nodeFrom;
        private Color nodeTo;
        private Color nodeEip;
        private Color nodeChoice;
        private Color nodeDefault;
        private Color nodeTransform;
        private Color nodeProcessor;
        private Color nodeExternal;
        private Color cardBg;
        private Color cardBorder;
        private Color cardText;
        private Color cardDetail;
        private Color warning;
        private Color warningBg;
        private Color warningText;
        private Color badgeText;
        private int tint;

        /**
         * The colors of a theme: a preset (dark, light, colorful, transparent) or a spec of {@code key=color} pairs
         * separated by colons, on top of the dark theme.
         */
        public static DiagramColors parse(String spec) {
            // no spec is the dark theme (the presets are an immutable map, which cannot look up null)
            String resolved = spec == null ? DARK_COLORS : COLOR_PRESETS.getOrDefault(spec, spec);
            Map<String, String> map = new HashMap<>();
            for (String entry : DARK_COLORS.split(":")) {
                int eq = entry.indexOf('=');
                if (eq > 0) {
                    map.put(entry.substring(0, eq), entry.substring(eq + 1));
                }
            }
            for (String entry : resolved.split(":")) {
                int eq = entry.indexOf('=');
                if (eq > 0) {
                    map.put(entry.substring(0, eq), entry.substring(eq + 1));
                }
            }
            DiagramColors c = new DiagramColors();
            c.bg = parseColor(map.get("bg"));
            c.text = parseColor(map.getOrDefault("text", "#ffffff"));
            c.arrow = parseColor(map.getOrDefault("arrow", "#b4b4b4"));
            c.counter = parseColor(map.getOrDefault("counter", "#2e7d32"));
            c.counterFail = parseColor(map.getOrDefault("counterFail", "#ff0000"));
            c.routeLabel = parseColor(map.getOrDefault("label", "#c8c8c8"));
            c.nodeFrom = parseColor(map.getOrDefault("from", "#2e7d32"));
            c.nodeTo = parseColor(map.getOrDefault("to", "#1565c0"));
            c.nodeEip = parseColor(map.getOrDefault("eip", "#9c27b0"));
            c.nodeChoice = parseColor(map.getOrDefault("choice", "#e65100"));
            c.nodeDefault = parseColor(map.getOrDefault("default", "#455a64"));
            c.nodeTransform = parseColor(map.getOrDefault("transform", "#00838f"));
            c.nodeProcessor = parseColor(map.getOrDefault("processor", "#d84315"));
            c.nodeExternal = parseColor(map.getOrDefault("external", "#0277bd"));
            c.cardBg = parseColor(map.getOrDefault("card", "#151b23"));
            c.cardBorder = parseColor(map.getOrDefault("cardBorder", "#3d444d"));
            c.cardText = parseColor(map.getOrDefault("cardText", "#f0f6fc"));
            c.cardDetail = parseColor(map.getOrDefault("cardDetail", "#9198a1"));
            c.warning = parseColor(map.getOrDefault("warning", "#d29922"));
            c.warningBg = parseColor(map.getOrDefault("warningBg", "#272115"));
            c.warningText = parseColor(map.getOrDefault("warningText", "#e3b341"));
            c.badgeText = parseColor(map.getOrDefault("badgeText", "#1f2328"));
            c.tint = parseTint(map.get("tint"));
            return c;
        }

        private static int parseTint(String value) {
            try {
                return value == null ? 0 : Math.max(0, Math.min(100, Integer.parseInt(value.trim())));
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        private static Color parseColor(String value) {
            if (value == null || value.isEmpty()) {
                return null;
            }
            if (value.startsWith("#")) {
                try {
                    return new Color(Integer.parseInt(value.substring(1), 16));
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            Integer idx = Colors.rgbColor(value);
            if (idx != null) {
                return new Color(Colors.rgbColor(idx));
            }
            return null;
        }

        public Color getBg() {
            return bg;
        }

        public Color getText() {
            return text;
        }

        public Color getCounter() {
            return counter;
        }

        public Color getCounterFail() {
            return counterFail;
        }

        public Color getArrow() {
            return arrow;
        }

        public Color getRouteLabel() {
            return routeLabel;
        }

        public Color getNodeFrom() {
            return nodeFrom;
        }

        public Color getNodeTo() {
            return nodeTo;
        }

        public Color getNodeEip() {
            return nodeEip;
        }

        public Color getNodeChoice() {
            return nodeChoice;
        }

        public Color getNodeDefault() {
            return nodeDefault;
        }

        public Color getNodeTransform() {
            return nodeTransform;
        }

        public Color getNodeProcessor() {
            return nodeProcessor;
        }

        public Color getNodeExternal() {
            return nodeExternal;
        }

        public Color getCardBg() {
            return cardBg;
        }

        public Color getCardBorder() {
            return cardBorder;
        }

        public Color getCardText() {
            return cardText;
        }

        public Color getCardDetail() {
            return cardDetail;
        }

        public Color getWarning() {
            return warning;
        }

        public Color getWarningBg() {
            return warningBg;
        }

        public Color getWarningText() {
            return warningText;
        }

        /**
         * How much of the color of the kind of step is in the background of its card, in percent, and half of it in the
         * background of its block; 0 for cards without a tint.
         */
        public int getTint() {
            return tint;
        }

        public Color getBadgeText() {
            return badgeText;
        }
    }

    public BufferedImage renderDiagram(
            List<LayoutRoute> layoutRoutes, int totalHeight, DiagramColors colors,
            Set<String> highlightedNodeIds, RouteDiagramHelper.HighlightStyle highlightStyle) {
        int imgWidth = imageWidth(layoutRoutes);
        int imgHeight = totalHeight + PADDING;

        if (imgWidth > MAX_IMAGE_DIMENSION || imgHeight > MAX_IMAGE_DIMENSION) {
            throw new IllegalStateException(
                    "Diagram too large (" + imgWidth / SCALE + "x" + imgHeight / SCALE
                                            + " logical pixels). Use --filter to narrow the routes displayed,"
                                            + " or --zoom=fit to draw the steps smaller.");
        }

        int imageType = colors.getBg() == null ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage image = new BufferedImage(imgWidth, imgHeight, imageType);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

            if (colors.getBg() != null) {
                g.setColor(colors.getBg());
                g.fillRect(0, 0, imgWidth, imgHeight);
            }

            for (LayoutRoute lr : layoutRoutes) {
                drawErrorFrame(g, lr, colors, imgWidth);
                drawRoute(g, lr, colors, highlightedNodeIds, highlightStyle);
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    public BufferedImage renderDiagram(List<LayoutRoute> layoutRoutes, int totalHeight, DiagramColors colors) {
        int imgWidth = imageWidth(layoutRoutes);
        int imgHeight = totalHeight + PADDING;

        if (imgWidth > MAX_IMAGE_DIMENSION || imgHeight > MAX_IMAGE_DIMENSION) {
            throw new IllegalStateException(
                    "Diagram too large (" + imgWidth / SCALE + "x" + imgHeight / SCALE
                                            + " logical pixels). Use --filter to narrow the routes displayed,"
                                            + " or --zoom=fit to draw the steps smaller.");
        }

        int imageType = colors.getBg() == null ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage image = new BufferedImage(imgWidth, imgHeight, imageType);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

            if (colors.getBg() != null) {
                g.setColor(colors.getBg());
                g.fillRect(0, 0, imgWidth, imgHeight);
            }

            for (LayoutRoute lr : layoutRoutes) {
                drawErrorFrame(g, lr, colors, imgWidth);
                drawRoute(g, lr, colors);
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    /**
     * The height of a line of text in the error frame, in layout units: for {@link RouteErrorFrame#add}.
     *
     * @param fontSize the font size, in logical pixels, as given to the renderer before scaling
     */
    public static int rowHeight(int fontSize) {
        return (fontSize * SCALE + SCALE) * 3 / 2;
    }

    /**
     * The width of the image of the routes: as wide as the widest route, and the lines of the error frames and the
     * labels of the routes (wider than the cells of an overview).
     */
    public int imageWidth(List<LayoutRoute> layoutRoutes) {
        int width = layoutRoutes.stream().mapToInt(lr -> lr.maxX).max().orElse(400) + PADDING;
        Graphics2D measure = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        try {
            measure.setFont(new Font("SansSerif", Font.PLAIN, fontSizeLabel));
            for (LayoutRoute lr : layoutRoutes) {
                if (lr.errorFrame != null) {
                    for (String line : lr.errorFrame.lines()) {
                        width = Math.max(width, 2 * PADDING + measure.getFontMetrics().stringWidth(line));
                    }
                }
            }
            measure.setFont(new Font("SansSerif", Font.BOLD, fontSizeLabel));
            for (LayoutRoute lr : layoutRoutes) {
                width = Math.max(width, 2 * PADDING + measure.getFontMetrics().stringWidth(label(lr)));
            }
        } finally {
            measure.dispose();
        }
        return width;
    }

    private static String label(LayoutRoute lr) {
        String label = lr.routeId;
        if (lr.source != null && !lr.source.isEmpty()) {
            label += " (" + lr.source + ")";
        }
        return label;
    }

    /** The frame of the error handling of a route, dashed, below its steps, with its title and lines. */
    private void drawErrorFrame(Graphics2D g, LayoutRoute lr, DiagramColors colors, int imgWidth) {
        RouteErrorFrame frame = lr.errorFrame;
        if (frame == null) {
            return;
        }
        int left = PADDING / 2;
        Color c = colors.getArrow();
        g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 160));
        g.setStroke(DASHED_STROKE);
        g.drawRoundRect(left, frame.topY(), imgWidth - 2 * left, frame.bottomY() - frame.topY(), ARC, ARC);
        g.setStroke(new BasicStroke(STROKE_WIDTH));
        g.setFont(new Font("SansSerif", Font.PLAIN, fontSizeLabel));
        FontMetrics fm = g.getFontMetrics();
        String title = " " + TopologyErrorFrame.TITLE + " ";
        int titleX = left + 2 * ARC;
        if (colors.getBg() != null) {
            g.setColor(colors.getBg());
            g.fillRect(titleX, frame.topY() - fm.getAscent() / 2, fm.stringWidth(title), fm.getAscent());
        }
        g.setColor(colors.getRouteLabel());
        g.drawString(title, titleX, frame.topY() + fm.getAscent() / 2 - fm.getDescent() / 2);
        int y = frame.topY() + fm.getHeight() + fm.getAscent() / 2;
        for (String line : frame.lines()) {
            g.drawString(line, PADDING, y);
            y += fontSizeLabel * 3 / 2;
        }
    }

    private void drawRoute(
            Graphics2D g, LayoutRoute lr, DiagramColors colors,
            Set<String> highlightedNodeIds, RouteDiagramHelper.HighlightStyle highlightStyle) {
        gap = lr.gap;
        bodyMarks = lr.bodyMarks;
        g.setColor(colors.getRouteLabel());
        g.setFont(new Font("SansSerif", Font.BOLD, fontSizeLabel));
        g.drawString(label(lr), PADDING, lr.labelY + LABEL_TEXT_BASELINE);

        g.setStroke(new BasicStroke(STROKE_WIDTH));

        for (LayoutNode ln : lr.nodes) {
            // the blocks of bare steps and cells have no frame
            if (density.boxed() && ln.treeNode != null && RouteDiagramLayoutEngine.hasScope(ln.treeNode)) {
                drawScopeBox(g, ln, colors);
            }
        }

        for (LayoutNode ln : lr.nodes) {
            if (ln.parentNode != null) {
                boolean highlightArrow = highlightedNodeIds != null
                        && isHighlighted(ln, highlightedNodeIds)
                        && isHighlighted(ln.parentNode, highlightedNodeIds);
                if (ln.connectFromMerge) {
                    drawArrowFromMerge(g, ln, colors, highlightArrow, highlightStyle);
                } else {
                    drawArrow(g, ln.parentNode, ln, colors, highlightArrow, highlightStyle);
                }
            }
        }

        if (lr.bodyTypes) {
            for (LayoutNode ln : lr.nodes) {
                drawBodyTypes(g, ln, colors);
            }
        }

        // find the last highlighted node (for FAIL mode box highlighting)
        LayoutNode lastHighlightedNode = null;
        if (highlightedNodeIds != null && highlightStyle == RouteDiagramHelper.HighlightStyle.FAIL) {
            for (LayoutNode ln : lr.nodes) {
                if (isHighlighted(ln, highlightedNodeIds)) {
                    lastHighlightedNode = ln;
                }
            }
        }

        for (LayoutNode ln : lr.nodes) {
            drawNode(g, ln, colors, ln == lastHighlightedNode);
        }

        for (RouteDiagramLayoutEngine.Callout c : lr.callouts) {
            drawProblems(g, c, colors, lr.problemList, c.node == lastHighlightedNode);
        }
    }

    /**
     * The problems of a step ({@link RouteDiagramLayoutEngine#setProblems}): a warning border and a badge on its card,
     * and their text in a callout beside the route, pointed at the card, or in an entry of the numbered list below the
     * route, with the number of the badge.
     */
    private void drawProblems(
            Graphics2D g, RouteDiagramLayoutEngine.Callout c, DiagramColors colors, boolean list,
            boolean highlightFail) {
        LayoutNode node = c.node;
        String mark = list ? Integer.toString(c.number) : "!";
        if (!density.boxed()) {
            // a ring around the mark or the cell, and the badge before it
            if (!highlightFail) {
                drawRing(g, node, colors.getWarning());
            }
            drawBadge(g, node.x - 11 * SCALE, markY(node) + markSize() / 2, mark, colors);
        } else {
            if (!highlightFail) {
                g.setColor(colors.getWarning());
                g.setStroke(new BasicStroke(HIGHLIGHT_STROKE_WIDTH));
                g.drawRoundRect(node.x, node.y, nodeWidth, node.height, ARC, ARC);
            }
            drawBadge(g, node.x + nodeWidth - 2 * SCALE, node.y + 2 * SCALE, mark, colors);
        }

        Font font = new Font("SansSerif", Font.PLAIN, fontSizeNode);
        FontMetrics fm = g.getFontMetrics(font);
        int pad = RouteDiagramLayoutEngine.CALLOUT_PAD;
        int textX;
        int textWidth;
        int baseline;
        if (list) {
            drawBadge(g, c.x + RouteDiagramLayoutEngine.PROBLEM_NUMBER_WIDTH / 2, c.y + fm.getHeight() / 2, mark, colors);
            textX = c.x + RouteDiagramLayoutEngine.PROBLEM_NUMBER_WIDTH;
            textWidth = c.width - RouteDiagramLayoutEngine.PROBLEM_NUMBER_WIDTH;
            baseline = c.y + fm.getAscent();
            g.setColor(colors.getRouteLabel());
        } else {
            // the pointer from the card to its callout
            int cardY = node.y + node.height / 2;
            int pointY = Math.max(c.y + pad, Math.min(cardY, c.y + c.height - pad));
            g.setColor(colors.getWarning());
            g.setStroke(new BasicStroke(STROKE_WIDTH));
            g.drawLine(node.x + nodeWidth, cardY, c.x, pointY);
            g.setColor(colors.getWarningBg());
            g.fillRoundRect(c.x, c.y, c.width, c.height, ARC, ARC);
            g.setColor(colors.getWarning());
            g.setStroke(new BasicStroke(BORDER_STROKE_WIDTH));
            g.drawRoundRect(c.x, c.y, c.width, c.height, ARC, ARC);
            textX = c.x + pad;
            textWidth = c.width - 2 * pad;
            baseline = c.y + pad + fm.getAscent();
            g.setColor(colors.getWarningText());
        }
        g.setFont(font);
        for (String line : c.lines) {
            g.drawString(fit(fm, line, textWidth), textX, baseline);
            baseline += fm.getHeight();
        }
        g.setStroke(new BasicStroke(STROKE_WIDTH));
    }

    /** A badge of a problem: a circle of the warning color with a mark ("!" or the number of the problem). */
    private void drawBadge(Graphics2D g, int cx, int cy, String mark, DiagramColors colors) {
        int d = 18 * SCALE;
        g.setColor(colors.getWarning());
        g.fillOval(cx - d / 2, cy - d / 2, d, d);
        Font font = new Font("SansSerif", Font.BOLD, fontSizeNode - SCALE);
        FontMetrics fm = g.getFontMetrics(font);
        g.setFont(font);
        g.setColor(colors.getBadgeText());
        g.drawString(mark, cx - fm.stringWidth(mark) / 2, cy - fm.getHeight() / 2 + fm.getAscent());
    }

    private void drawRoute(Graphics2D g, LayoutRoute lr, DiagramColors colors) {
        drawRoute(g, lr, colors, null, null);
    }

    private static boolean isHighlighted(LayoutNode node, Set<String> highlightedNodeIds) {
        return node.id != null && highlightedNodeIds.contains(node.id);
    }

    private static Color highlightColor(RouteDiagramHelper.HighlightStyle style) {
        return style == RouteDiagramHelper.HighlightStyle.FAIL
                ? HIGHLIGHT_FAIL_COLOR
                : HIGHLIGHT_SUCCESS_COLOR;
    }

    private void drawScopeBox(Graphics2D g, LayoutNode scopeNode, DiagramColors colors) {
        Bounds box = scopeBox(scopeNode);
        if (colors.getTint() > 0) {
            Color kind = getNodeColor(scopeNode.type, colors);
            g.setColor(mix(colors.getCardBg(), kind, colors.getTint() / 2));
            g.fillRoundRect(box.minX, box.minY, box.maxX - box.minX, box.maxY - box.minY, ARC, ARC);
            g.setColor(new Color(kind.getRed(), kind.getGreen(), kind.getBlue(), 140));
            g.setStroke(new BasicStroke(BORDER_STROKE_WIDTH));
            g.drawRoundRect(box.minX, box.minY, box.maxX - box.minX, box.maxY - box.minY, ARC, ARC);
            return;
        }
        Color c = colors.getArrow();
        g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 140));
        g.setStroke(DASHED_STROKE);
        g.drawRoundRect(box.minX, box.minY, box.maxX - box.minX, box.maxY - box.minY, ARC, ARC);
    }

    /** The dashed box around a step with a scope (such as a split) and its steps. */
    private Bounds scopeBox(LayoutNode scopeNode) {
        Bounds bounds = new Bounds(
                scopeNode.x, scopeNode.y,
                scopeNode.x + nodeWidth, scopeNode.y + scopeNode.height);
        for (TreeNode child : scopeNode.treeNode.children) {
            RouteDiagramLayoutEngine.expandBoundsForBox(child, bounds, nodeWidth);
        }
        return new Bounds(
                bounds.minX - SCOPE_BOX_PAD, bounds.minY - SCOPE_BOX_PAD,
                bounds.maxX + SCOPE_BOX_PAD, bounds.maxY + SCOPE_BOX_PAD);
    }

    /**
     * The widest the label of the body types of a step can be: wider than a step, and inside the dashed box the step is
     * in, as the overhang is only made room for at the sides of the route.
     */
    private int bodyTypesLabelWidth(LayoutNode node) {
        int maxWidth = RouteDiagramLayoutEngine.bodyTypesLabelWidth(nodeWidth);
        TreeNode scope = node.treeNode.parent;
        while (scope != null && !RouteDiagramLayoutEngine.hasScope(scope)) {
            scope = scope.parent;
        }
        if (scope != null && scope.layoutNode != null) {
            Bounds box = scopeBox(scope.layoutNode);
            int cx = node.x + nodeWidth / 2;
            int room = 2 * (Math.min(cx - box.minX, box.maxX - cx) - 4 * SCALE);
            maxWidth = Math.min(maxWidth, room);
        }
        return maxWidth;
    }

    private int getTopY(LayoutNode node) {
        if (!density.boxed()) {
            return markY(node);
        }
        return node.treeNode != null && RouteDiagramLayoutEngine.hasScope(node.treeNode)
                ? node.y - SCOPE_BOX_PAD : node.y;
    }

    /** Where the arrows meet a step: the middle of its card, the middle of the mark of a bare step. */
    private int centerX(LayoutNode node) {
        return density == RouteDensity.BARE ? node.x + markSize() / 2 : node.x + nodeWidth / 2;
    }

    /** The bottom of a step, where its arrows start. */
    private int bottomY(LayoutNode node) {
        return density.boxed() ? node.y + node.height : markY(node) + markSize();
    }

    /** The size of the mark of a bare step, or of the cell of a step at the overview. */
    private int markSize() {
        return density == RouteDensity.OVERVIEW ? nodeWidth : RouteDiagramLayoutEngine.BARE_MARK_SIZE;
    }

    /** The top of the mark of a bare step, or of a cell: in the middle of the row of its text. */
    private int markY(LayoutNode node) {
        return node.y + (node.height - markSize()) / 2;
    }

    /** The end of an arrow at the top of a step: its head at a card, the line up to the mark of a bare step. */
    private void drawArrowEnd(Graphics2D g, int x, int y) {
        if (density.boxed()) {
            drawArrowHead(g, x, y);
        }
    }

    /** Where the line of an arrow ends: above its head at a card, at the mark of a bare step or a cell. */
    private int lineEndY(int toTy) {
        return density.boxed() ? toTy - ARROW_SIZE / 2 : toTy - SCALE;
    }

    /** The baseline of the counts at the head of an arrow; none at the overview, where the steps are close. */
    private int counterBaseline(int toTy) {
        return density == RouteDensity.BARE ? toTy - 3 * SCALE : toTy - 2 - fontSizeNode;
    }

    private void drawArrowFromMerge(
            Graphics2D g, LayoutNode to, DiagramColors colors,
            boolean highlighted, RouteDiagramHelper.HighlightStyle highlightStyle) {
        var stat = metrics ? to.treeNode.info.stat : null;
        long total = stat != null ? stat.exchangesTotal : 0;
        long failed = stat != null ? stat.exchangesFailed : 0;
        long ok = total - failed;

        if (highlighted) {
            g.setColor(highlightColor(highlightStyle));
            g.setStroke(new BasicStroke(HIGHLIGHT_STROKE_WIDTH));
        } else {
            g.setColor(colors.getArrow());
            if (!metrics || total > 0) {
                g.setStroke(new BasicStroke(STROKE_WIDTH));
            } else {
                g.setStroke(DASHED_STROKE);
            }
        }

        int toCx = centerX(to);
        int toTy = getTopY(to);
        int mergeCx = to.mergeCx;
        int mergeY = to.mergeY;
        if (!density.boxed() && to.parentNode != null && to.parentNode.treeNode != null) {
            // a block without a frame: the last step of each of its branches joins the arrow to the next step
            int joinY = mergeY + gap / 2;
            int minX = toCx;
            int maxX = toCx;
            for (LayoutNode end : blockEnds(to.parentNode.treeNode, new ArrayList<>())) {
                int cx = centerX(end);
                g.drawLine(cx, bottomY(end), cx, joinY);
                minX = Math.min(minX, cx);
                maxX = Math.max(maxX, cx);
            }
            g.drawLine(minX, joinY, maxX, joinY);
            g.drawLine(toCx, joinY, toCx, lineEndY(toTy));
            drawArrowEnd(g, toCx, toTy);
            drawCounters(g, colors, toCx, toTy, ok, failed);
            return;
        }

        if (mergeCx == toCx) {
            g.drawLine(mergeCx, mergeY, toCx, lineEndY(toTy));
        } else {
            int midY = mergeY + gap / 2;
            g.drawLine(mergeCx, mergeY, mergeCx, midY);
            g.drawLine(mergeCx, midY, toCx, midY);
            g.drawLine(toCx, midY, toCx, lineEndY(toTy));
        }
        drawArrowEnd(g, toCx, toTy);
        drawCounters(g, colors, toCx, toTy, ok, failed);
    }

    /** The last steps of a block: of each of its branches, or the last step in it. */
    private static List<LayoutNode> blockEnds(TreeNode node, List<LayoutNode> ends) {
        if (node.children.isEmpty() || node.table) {
            if (node.layoutNode != null) {
                ends.add(node.layoutNode);
            }
        } else if (RouteDiagramLayoutEngine.isBranching(node)) {
            for (List<TreeNode> column : RouteDiagramLayoutEngine.columns(node)) {
                blockEnds(column.get(column.size() - 1), ends);
            }
        } else {
            blockEnds(node.children.get(node.children.size() - 1), ends);
        }
        return ends;
    }

    /** The counts at the head of an arrow, ok right of it and failed left of it; none at the overview. */
    private void drawCounters(Graphics2D g, DiagramColors colors, int toCx, int toTy, long ok, long failed) {
        if (density == RouteDensity.OVERVIEW) {
            return;
        }
        if (ok > 0) {
            g.setColor(colors.getCounter());
            g.drawString("" + ok, toCx + 2 + fontSizeNode, counterBaseline(toTy));
        }
        if (failed > 0) {
            g.setColor(colors.getCounterFail());
            int width = g.getFontMetrics().stringWidth("" + failed);
            g.drawString("" + failed, toCx - 2 - fontSizeNode - width, counterBaseline(toTy));
        }
    }

    /**
     * A step as a card: a card with a soft shadow, the icon of its kind in a circle of the color of the kind, its title
     * in bold and its detail below (laid out by {@link RouteDiagramLayoutEngine#setCardStyle}).
     */
    private void drawNode(Graphics2D g, LayoutNode node, DiagramColors colors, boolean highlightFail) {
        switch (density) {
            case COMPACT -> drawCompactCard(g, node, colors, highlightFail);
            case BARE -> drawBareStep(g, node, colors, highlightFail);
            case OVERVIEW -> drawCell(g, node, colors, highlightFail);
            default -> drawCard(g, node, colors, highlightFail);
        }
    }

    private void drawCard(Graphics2D g, LayoutNode node, DiagramColors colors, boolean highlightFail) {
        int x = node.x;
        int y = node.y;
        int h = node.height;
        drawCardFrame(g, node, colors, highlightFail);

        // the icon of the kind of step, in a circle of its color
        int d = RouteDiagramLayoutEngine.CARD_ICON_SIZE;
        drawIcon(g, node, colors, x + RouteDiagramLayoutEngine.CARD_PAD, y + (h - d) / 2, d);
        if (colors.getTint() > 0) {
            drawEndpointIcon(g, node, colors);
        }

        // the title, and the detail below it, centered in the height of the card
        List<String> lines = node.wrappedLines;
        int textX = x + RouteDiagramLayoutEngine.CARD_TEXT_INSET;
        int maxWidth = nodeWidth - RouteDiagramLayoutEngine.CARD_TEXT_INSET - RouteDiagramLayoutEngine.CARD_PAD;
        g.setFont(RouteDiagramLayoutEngine.cardTitleFont(fontSizeNode));
        FontMetrics titleFm = g.getFontMetrics();
        Font detailFont = new Font("SansSerif", Font.PLAIN, fontSizeNode);
        FontMetrics detailFm = g.getFontMetrics(detailFont);
        int textHeight = titleFm.getHeight() + (lines.size() - 1) * detailFm.getHeight();
        int baseline = y + (h - textHeight) / 2 + titleFm.getAscent();
        g.setColor(colors.getCardText());
        g.drawString(fit(titleFm, lines.get(0), maxWidth), textX, baseline);
        g.setFont(detailFont);
        g.setColor(colors.getCardDetail());
        baseline += titleFm.getDescent() + detailFm.getAscent();
        for (int i = 1; i < lines.size(); i++) {
            g.drawString(fit(detailFm, lines.get(i), maxWidth), textX, baseline);
            baseline += detailFm.getHeight();
        }
    }

    /** The card of a step and its shadow, with a red border when the step is where a highlighted path failed. */
    private void drawCardFrame(Graphics2D g, LayoutNode node, DiagramColors colors, boolean highlightFail) {
        int x = node.x;
        int y = node.y;
        int h = node.height;
        g.setColor(CARD_SHADOW_SOFT);
        g.fillRoundRect(x - SCALE, y + SCALE, nodeWidth + 2 * SCALE, h + 2 * SCALE, ARC + 2 * SCALE, ARC + 2 * SCALE);
        g.setColor(CARD_SHADOW);
        g.fillRoundRect(x, y + SCALE, nodeWidth, h, ARC, ARC);
        Color kind = getNodeColor(node.type, colors);
        g.setColor(mix(colors.getCardBg(), kind, colors.getTint()));
        g.fillRoundRect(x, y, nodeWidth, h, ARC, ARC);
        if (highlightFail) {
            g.setColor(HIGHLIGHT_FAIL_COLOR);
            g.setStroke(new BasicStroke(HIGHLIGHT_STROKE_WIDTH));
        } else {
            g.setColor(colors.getTint() > 0 ? kind : colors.getCardBorder());
            g.setStroke(new BasicStroke(BORDER_STROKE_WIDTH));
        }
        g.drawRoundRect(x, y, nodeWidth, h, ARC, ARC);
    }

    /** A color with the given percentage of another color in it. */
    private static Color mix(Color base, Color other, int percent) {
        return new Color(
                base.getRed() + (other.getRed() - base.getRed()) * percent / 100,
                base.getGreen() + (other.getGreen() - base.getGreen()) * percent / 100,
                base.getBlue() + (other.getBlue() - base.getBlue()) * percent / 100);
    }

    /**
     * What an endpoint talks to (a queue, a file, a database, ...), as a small icon in the top right corner of its
     * card.
     */
    private void drawEndpointIcon(Graphics2D g, LayoutNode node, DiagramColors colors) {
        Shape icon = node.wrappedLines.size() < 2
                ? null : RouteDiagramIcons.endpointIcon(node.type, node.wrappedLines.get(1));
        if (icon == null) {
            return;
        }
        double scale = (double) ENDPOINT_ICON / RouteDiagramIcons.GRID;
        AffineTransform at = AffineTransform.getTranslateInstance(
                node.x + nodeWidth - ENDPOINT_ICON - 8.0 * SCALE, node.y + 7.0 * SCALE);
        at.scale(scale, scale);
        g.setColor(getNodeColor(node.type, colors));
        g.setStroke(new BasicStroke(CARD_ICON_STROKE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(at.createTransformedShape(icon));
        g.setStroke(new BasicStroke(STROKE_WIDTH));
    }

    /** The icon of the kind of step in a circle of the color of the kind, of the given diameter. */
    private void drawIcon(Graphics2D g, LayoutNode node, DiagramColors colors, int circleX, int circleY, int d) {
        g.setColor(getNodeColor(node.type, colors));
        g.fillOval(circleX, circleY, d, d);
        int glyph = CARD_ICON_GLYPH * d / RouteDiagramLayoutEngine.CARD_ICON_SIZE;
        double scale = (double) glyph / RouteDiagramIcons.GRID;
        AffineTransform at = new AffineTransform();
        at.translate(circleX + (d - glyph) / 2.0, circleY + (d - glyph) / 2.0);
        at.scale(scale, scale);
        g.setColor(Color.WHITE);
        float stroke = d == RouteDiagramLayoutEngine.CARD_ICON_SIZE
                ? CARD_ICON_STROKE_WIDTH : CARD_ICON_STROKE_WIDTH * d / RouteDiagramLayoutEngine.CARD_ICON_SIZE;
        g.setStroke(new BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(at.createTransformedShape(RouteDiagramIcons.iconFor(node.type)));
        g.setStroke(new BasicStroke(STROKE_WIDTH));
    }

    /**
     * The title of a step (the kind, in bold) and its detail after it on one line, cut to the width.
     *
     * @return where the text ends
     */
    private int drawOneLine(
            Graphics2D g, LayoutNode node, int x, int centerY, int maxWidth, Color titleColor, Color detailColor) {
        List<String> lines = node.wrappedLines;
        Font titleFont = RouteDiagramLayoutEngine.cardTitleFont(fontSizeNode);
        FontMetrics titleFm = g.getFontMetrics(titleFont);
        Font detailFont = new Font("SansSerif", Font.PLAIN, fontSizeNode);
        FontMetrics detailFm = g.getFontMetrics(detailFont);
        int baseline = centerY - titleFm.getHeight() / 2 + titleFm.getAscent();
        String title = fit(titleFm, lines.get(0), maxWidth);
        g.setFont(titleFont);
        g.setColor(titleColor);
        g.drawString(title, x, baseline);
        int end = x + titleFm.stringWidth(title);
        if (lines.size() > 1) {
            String detail = String.join(" \u00b7 ", lines.subList(1, lines.size()));
            int detailX = end + detailFm.stringWidth("  ");
            int room = x + maxWidth - detailX;
            if (room > detailFm.stringWidth("\u2026") * 2) {
                detail = fit(detailFm, detail, room);
                g.setFont(detailFont);
                g.setColor(detailColor);
                g.drawString(detail, detailX, baseline);
                end = detailX + detailFm.stringWidth(detail);
            }
        }
        return end;
    }

    /** A step at the compact density: a card of one line, the icon smaller, the title and the detail after it. */
    private void drawCompactCard(Graphics2D g, LayoutNode node, DiagramColors colors, boolean highlightFail) {
        drawCardFrame(g, node, colors, highlightFail);
        int d = RouteDiagramLayoutEngine.COMPACT_ICON_SIZE;
        int circleX = node.x + RouteDiagramLayoutEngine.CARD_PAD;
        drawIcon(g, node, colors, circleX, node.y + (node.height - d) / 2, d);
        int textX = circleX + d + RouteDiagramLayoutEngine.CARD_PAD;
        int maxWidth = node.x + nodeWidth - RouteDiagramLayoutEngine.CARD_PAD - textX;
        drawOneLine(g, node, textX, node.y + node.height / 2, maxWidth, colors.getCardText(), colors.getCardDetail());
    }

    /**
     * A step at the bare density: a mark of the color of its kind (a triangle for the from, a diamond for a step with
     * steps in it, an open diamond for a branch, a dot for a step), and its title and detail on one row after it, up to
     * half way to the next branch.
     */
    private void drawBareStep(Graphics2D g, LayoutNode node, DiagramColors colors, boolean highlightFail) {
        int m = markSize();
        drawMark(g, node, colors, node.x, markY(node), m, true);
        if (highlightFail) {
            drawRing(g, node, HIGHLIGHT_FAIL_COLOR);
        }
        int textX = node.x + m + RouteDiagramLayoutEngine.BARE_TEXT_GAP;
        if (bodyMarks && bodyKindsMarked(node)) {
            drawBodyMark(g, colors, textX, node.y + node.height / 2);
            textX += fontSizeNode + RouteDiagramLayoutEngine.BARE_TEXT_GAP;
        }
        int maxWidth = node.x + nodeWidth + nodeWidth / 4 - textX;
        drawOneLine(g, node, textX, node.y + node.height / 2, maxWidth, colors.getRouteLabel(), colors.getRouteLabel());
    }

    /** A step at the overview: a cell of the color of its kind, the shape of the route without its text. */
    private void drawCell(Graphics2D g, LayoutNode node, DiagramColors colors, boolean highlightFail) {
        drawMark(g, node, colors, node.x, node.y, nodeWidth, false);
        if (highlightFail) {
            drawRing(g, node, HIGHLIGHT_FAIL_COLOR);
        }
        if (bodyMarks && bodyKindsMarked(node)) {
            // no room for the warning mark between the cells: a dot of its color at the corner of the cell
            int d = nodeWidth / 2;
            g.setColor(colors.getWarning());
            g.fillOval(node.x + nodeWidth - d / 2, node.y - d / 2, d, d);
        }
    }

    /** The mark of a step: a triangle for the from, a diamond for a step with steps in it, else a dot or a cell. */
    private void drawMark(Graphics2D g, LayoutNode node, DiagramColors colors, int x, int y, int size, boolean bare) {
        g.setColor(getNodeColor(node.type, colors));
        boolean block = node.treeNode != null && !node.treeNode.children.isEmpty();
        boolean branch = BRANCH_CHILD_TYPES.contains(node.type);
        if ("from".equals(node.type)) {
            g.fillPolygon(new int[] { x, x + size, x }, new int[] { y, y + size / 2, y + size }, 3);
        } else if (block || branch) {
            Polygon diamond = new Polygon(
                    new int[] { x + size / 2, x + size, x + size / 2, x },
                    new int[] { y, y + size / 2, y + size, y + size / 2 }, 4);
            if (branch && bare) {
                // a branch: an open diamond
                g.setStroke(new BasicStroke(STROKE_WIDTH));
                g.drawPolygon(diamond);
            } else {
                g.fillPolygon(diamond);
            }
        } else if (bare) {
            g.fillOval(x, y, size, size);
        } else {
            g.fillRoundRect(x, y, size, size, size / 3, size / 3);
        }
    }

    /** A ring around the mark of a bare step or a cell: where a highlighted path failed, or a step has a problem. */
    private void drawRing(Graphics2D g, LayoutNode node, Color color) {
        int m = markSize();
        int pad = 4 * SCALE;
        g.setColor(color);
        g.setStroke(new BasicStroke(HIGHLIGHT_STROKE_WIDTH * 2 / 3));
        g.drawOval(node.x - pad, markY(node) - pad, m + 2 * pad, m + 2 * pad);
        g.setStroke(new BasicStroke(STROKE_WIDTH));
    }

    /** Whether the step is reached with bodies of more than one kind, or payloads of more than one format. */
    private static boolean bodyKindsMarked(LayoutNode node) {
        return node.treeNode != null
                && RouteDiagramBodyTypes.marked(node.treeNode.info.bodyKinds, node.treeNode.info.bodyFormats);
    }

    /** The warning mark of a step reached with bodies of more than one kind: the body types are not shown. */
    private void drawBodyMark(Graphics2D g, DiagramColors colors, int x, int centerY) {
        int icon = fontSizeNode;
        double scale = (double) icon / RouteDiagramIcons.GRID;
        AffineTransform at = new AffineTransform();
        at.translate(x, centerY - icon / 2.0);
        at.scale(scale, scale);
        g.setColor(colors.getWarning());
        g.setStroke(new BasicStroke(CARD_ICON_STROKE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(at.createTransformedShape(RouteDiagramIcons.icon("alert-triangle")));
        g.setStroke(new BasicStroke(STROKE_WIDTH));
    }

    /**
     * The body types the step has been reached with, as a label on the arrow into it, below the bend of the arrow and
     * above the counters of the metrics ({@link RouteDiagramLayoutEngine#setBodyTypes}), and inside the dashed box the
     * step is in ({@link #bodyTypesLabelWidth(LayoutNode)}), with the formats of the payloads after them
     * ({@code byte[] · json}). A step reached with bodies of more than one kind, or payloads of more than one format,
     * has a warning label: the warning icon, the types and their kinds.
     */
    private void drawBodyTypes(Graphics2D g, LayoutNode node, DiagramColors colors) {
        if (node.parentNode == null || node.tableRow || node.treeNode == null
                || node.treeNode.info.bodyTypes.isEmpty()) {
            return;
        }
        List<String> types = node.treeNode.info.bodyTypes;
        List<String> kinds = node.treeNode.info.bodyKinds;
        List<String> formats = node.treeNode.info.bodyFormats;
        boolean mixed = RouteDiagramBodyTypes.marked(kinds, formats);

        Font font = RouteDiagramLayoutEngine.bodyTypesFont(fontSizeNode);
        FontMetrics fm = g.getFontMetrics(font);
        int padX = 8 * SCALE;
        int icon = mixed ? fm.getAscent() : 0;
        int iconGap = mixed ? 4 * SCALE : 0;
        int maxWidth = bodyTypesLabelWidth(node);
        String text = RouteDiagramBodyTypes.fit(types, kinds, formats, fm, maxWidth - 2 * padX - icon - iconGap);
        int w = 2 * padX + icon + iconGap + fm.stringWidth(text);
        int h = RouteDiagramLayoutEngine.bodyTypesLabelHeight(fm);
        int startY = node.connectFromMerge ? node.mergeY : node.parentNode.y + node.parentNode.height;
        int x = centerX(node) - w / 2;
        int y = startY + RouteDiagramLayoutEngine.bodyTypesLabelOffset(gap);

        g.setColor(mixed ? colors.getWarningBg() : colors.getCardBg());
        g.fillRoundRect(x, y, w, h, h, h);
        g.setColor(mixed ? colors.getWarning() : colors.getCardBorder());
        g.setStroke(new BasicStroke(BORDER_STROKE_WIDTH));
        g.drawRoundRect(x, y, w, h, h, h);
        int textX = x + padX;
        if (mixed) {
            double scale = (double) icon / RouteDiagramIcons.GRID;
            AffineTransform at = new AffineTransform();
            at.translate(textX, y + (h - icon) / 2.0);
            at.scale(scale, scale);
            g.setStroke(new BasicStroke(CARD_ICON_STROKE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(at.createTransformedShape(RouteDiagramIcons.icon("alert-triangle")));
            textX += icon + iconGap;
        }
        g.setFont(font);
        g.setColor(mixed ? colors.getWarningText() : colors.getCardDetail());
        g.drawString(text, textX, y + (h - fm.getHeight()) / 2 + fm.getAscent());
        g.setStroke(new BasicStroke(STROKE_WIDTH));
    }

    /** The text cut with an ellipsis when it is wider than the given width. */
    static String fit(FontMetrics fm, String text, int maxWidth) {
        if (fm.stringWidth(text) <= maxWidth) {
            return text;
        }
        while (text.length() > 1 && fm.stringWidth(text + "…") > maxWidth) {
            text = text.substring(0, text.length() - 1);
        }
        return text + "…";
    }

    private void drawArrow(
            Graphics2D g, LayoutNode from, LayoutNode to, DiagramColors colors,
            boolean highlighted, RouteDiagramHelper.HighlightStyle highlightStyle) {
        var stat = metrics ? to.treeNode.info.stat : null;
        if (metrics && BRANCH_CHILD_TYPES.contains(to.type) && !to.treeNode.children.isEmpty()) {
            stat = to.treeNode.children.get(0).info.stat;
        }
        long total = stat != null ? stat.exchangesTotal : 0;
        long failed = stat != null ? stat.exchangesFailed : 0;
        long ok = total - failed;

        if (highlighted) {
            g.setColor(highlightColor(highlightStyle));
            g.setStroke(new BasicStroke(HIGHLIGHT_STROKE_WIDTH));
        } else {
            g.setColor(colors.getArrow());
            if (!metrics || total > 0) {
                g.setStroke(new BasicStroke(STROKE_WIDTH));
            } else {
                g.setStroke(DASHED_STROKE);
            }
        }

        int fromCx = centerX(from);
        int fromBy = bottomY(from);
        int toCx = centerX(to);
        int toTy = getTopY(to);

        if (fromCx == toCx) {
            g.drawLine(fromCx, fromBy, toCx, lineEndY(toTy));
        } else {
            int midY = (density.boxed() ? from.y + from.height : fromBy) + gap / 2;
            g.drawLine(fromCx, fromBy, fromCx, midY);
            g.drawLine(fromCx, midY, toCx, midY);
            g.drawLine(toCx, midY, toCx, lineEndY(toTy));
        }
        drawArrowEnd(g, toCx, toTy);
        drawCounters(g, colors, toCx, toTy, ok, failed);
    }

    private void drawArrowHead(Graphics2D g, int x, int y) {
        int[] xPoints = { x - ARROW_SIZE, x, x + ARROW_SIZE };
        int[] yPoints = { y - ARROW_SIZE, y, y - ARROW_SIZE };
        g.fillPolygon(xPoints, yPoints, 3);
    }

    private Color getNodeColor(String type, DiagramColors colors) {
        if (type == null) {
            return colors.getNodeDefault();
        }
        return switch (type) {
            case "from" -> colors.getNodeFrom();
            case "to", "toD", "wireTap", "enrich", "pollEnrich" -> colors.getNodeTo();
            case "choice", "when", "otherwise", "switch", "case" -> colors.getNodeChoice();
            case "marshal", "unmarshal", "transform", "setBody", "setHeader", "setProperty",
                    "convertBodyTo", "removeHeader", "removeHeaders", "removeProperty", "removeProperties" ->
                colors.getNodeTransform();
            case "bean", "process", "log", "script", "delay" -> colors.getNodeProcessor();
            case "filter", "split", "aggregate", "multicast", "recipientList",
                    "routingSlip", "dynamicRouter", "loadBalance",
                    "circuitBreaker", "onFallback", "saga", "idempotentConsumer", "cache", "step", "doTry", "doCatch",
                    "doFinally",
                    "onException", "onCompletion", "intercept",
                    "loop", "resequence", "throttle", "kamelet", "pipeline", "threads" ->
                colors.getNodeEip();
            default -> colors.getNodeDefault();
        };
    }

    /**
     * Used for testing
     */
    List<String> printTextDiagram(List<RouteInfo> routes) {
        return printTextDiagram(routes, RouteDiagramLayoutEngine.NodeLabelMode.CODE);
    }

    /**
     * Used for testing
     */
    List<String> printTextDiagram(List<RouteInfo> routes, RouteDiagramLayoutEngine.NodeLabelMode mode) {
        List<String> lines = new ArrayList<>();
        for (RouteInfo route : routes) {
            lines.add("");
            String header = "Route: " + route.routeId;
            if (route.source != null && !route.source.isEmpty()) {
                header += " (" + route.source + ")";
            }
            lines.add(header);

            TreeNode tree = RouteDiagramLayoutEngine.buildTree(route.nodes);
            if (tree != null) {
                printTreeNode(tree, "", true, true, lines, mode);
            }
            lines.add("");
        }
        return lines;
    }

    private void printTreeNode(
            TreeNode node, String prefix, boolean isLast, boolean isRoot, List<String> lines,
            RouteDiagramLayoutEngine.NodeLabelMode mode) {
        String connector;
        if (isRoot) {
            connector = "  ";
        } else if (isLast) {
            connector = "└── ";
        } else {
            connector = "├── ";
        }

        String typeTag = node.info.type != null ? "[" + node.info.type + "] " : "";
        String label = String.join(" | ", RouteDiagramLayoutEngine.resolveLabel(node.info, mode));

        lines.add(prefix + connector + typeTag + label);

        String childPrefix;
        if (isRoot) {
            childPrefix = prefix + "  ";
        } else if (isLast) {
            childPrefix = prefix + "    ";
        } else {
            childPrefix = prefix + "│   ";
        }

        for (int i = 0; i < node.children.size(); i++) {
            printTreeNode(node.children.get(i), childPrefix, i == node.children.size() - 1, false, lines, mode);
        }
    }
}
