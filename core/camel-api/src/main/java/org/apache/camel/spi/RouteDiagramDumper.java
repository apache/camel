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
package org.apache.camel.spi;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/**
 * To dump routes as visual diagrams as PNG images.
 *
 * @since 4.21
 */
public interface RouteDiagramDumper {

    enum NodeLabelMode {
        CODE,
        DESCRIPTION,
        BOTH
    }

    enum Theme {
        DARK,
        LIGHT,
        TRANSPARENT,
        /**
         * For documentation: each step in the color of its kind, each block in the color of its EIP, and an icon of
         * what an endpoint talks to.
         *
         * @since 4.25
         */
        COLORFUL
    }

    /**
     * How much room a step of a text diagram takes, as in the diagram of the Camel CLI.
     *
     * @since 4.25
     */
    enum Zoom {
        /** A box per step, with up to three lines of text. */
        DETAILED,
        /** A box per step with one line of text, the steps closer together. */
        COMPACT,
        /** No boxes: each step a mark and its text on one row, the branches side by side. */
        BARE,
        /** Each step a cell, to see the shape of a large route. */
        OVERVIEW,
        /** For each route the most detailed level in which it fits a number of rows. */
        FIT
    }

    /**
     * Service factory key.
     */
    String FACTORY = "route-diagram-dumper";

    /**
     * Dumps the routes as PNG files in the given file
     *
     * @param filter to filter routes
     * @param theme  the coloring theme
     * @param file   the name of the file to store
     */
    void dumpRoutesToFile(String filter, Theme theme, File file) throws IOException;

    /**
     * Dumps the routes as PNG files in the given file
     *
     * @param filter to filter routes
     * @param theme  the coloring theme
     * @param errors whether to draw the error handling of each route (its onException clauses) in a frame below its
     *               steps; otherwise only the steps of the route are drawn
     * @param file   the name of the file to store
     *
     * @since        4.24
     */
    default void dumpRoutesToFile(String filter, Theme theme, boolean errors, File file) throws IOException {
        dumpRoutesToFile(filter, theme, file);
    }

    /**
     * Dumps the routes as PNG files in the given folder
     *
     * @param filter to filter routes
     * @param theme  the coloring theme
     * @param folder the folder to store the files
     */
    void dumpRoutesToFolder(String filter, Theme theme, File folder) throws IOException;

    /**
     * Dumps the routes as PNG files in the given folder
     *
     * @param filter to filter routes
     * @param theme  the coloring theme
     * @param errors whether to draw the error handling of each route (its onException clauses) in a frame below its
     *               steps; otherwise only the steps of the route are drawn
     * @param folder the folder to store the files
     *
     * @since        4.24
     */
    default void dumpRoutesToFolder(String filter, Theme theme, boolean errors, File folder) throws IOException {
        dumpRoutesToFolder(filter, theme, folder);
    }

    /**
     * Dumps the routes as a PNG image
     *
     * @param filter to filter routes
     * @param theme  the coloring theme
     */
    default BufferedImage dumpRoutesAsImage(String filter, Theme theme) {
        return dumpRoutesAsImage(filter, theme, false, NodeLabelMode.CODE, 180, 12);
    }

    /**
     * Dumps the routes as a PNG image
     *
     * @param filter    to filter routes
     * @param theme     the coloring theme
     * @param metrics   whether to include live metric counters
     * @param nodeLabel what information to display in the nodes
     * @param nodeWidth the width in pixels of the node boxes
     * @param fontSize  the font size
     */
    BufferedImage dumpRoutesAsImage(
            String filter, Theme theme, boolean metrics,
            NodeLabelMode nodeLabel, int nodeWidth, int fontSize);

    /**
     * Dumps the routes as a PNG image
     *
     * @param filter    to filter routes
     * @param theme     the coloring theme
     * @param metrics   whether to include live metric counters
     * @param nodeLabel what information to display in the nodes
     * @param nodeWidth the width in pixels of the node boxes
     * @param fontSize  the font size
     * @param errors    whether to draw the error handling of each route (its onException clauses, where its failures go
     *                  and where it is reached on error from) in a frame below its steps; otherwise only the steps of
     *                  the route are drawn
     *
     * @since           4.24
     */
    default BufferedImage dumpRoutesAsImage(
            String filter, Theme theme, boolean metrics,
            NodeLabelMode nodeLabel, int nodeWidth, int fontSize, boolean errors) {
        return dumpRoutesAsImage(filter, theme, metrics, nodeLabel, nodeWidth, fontSize);
    }

    /**
     * Dumps the routes as a PNG image at a zoom level
     *
     * @param filter    to filter routes
     * @param theme     the coloring theme
     * @param metrics   whether to include live metric counters
     * @param nodeLabel what information to display in the nodes
     * @param nodeWidth the width in pixels of the node boxes
     * @param fontSize  the font size
     * @param errors    whether to draw the error handling of each route in a frame below its steps
     * @param zoom      how much room a step takes: detailed (cards with the title and the detail below it), compact
     *                  (cards of one line), bare (a mark and the text on one row), overview (a cell per step) or fit
     *                  (the most detailed of them in which the image is not taller than the height)
     * @param height    with {@link Zoom#FIT}, the tallest the image can be in pixels (before scaling); 0 or less for
     *                  the largest image that can be drawn
     *
     * @since           4.25
     */
    default BufferedImage dumpRoutesAsImage(
            String filter, Theme theme, boolean metrics,
            NodeLabelMode nodeLabel, int nodeWidth, int fontSize, boolean errors, Zoom zoom, int height) {
        return dumpRoutesAsImage(filter, theme, metrics, nodeLabel, nodeWidth, fontSize, errors);
    }

    /**
     * Converts the image to base64
     */
    String imageToBase64(BufferedImage image) throws IOException;

    /**
     * Dumps the routes as ASCII art text
     *
     * @param filter to filter routes
     */
    default String dumpRoutesAsAsciiArt(String filter) {
        return dumpRoutesAsAsciiArt(filter, NodeLabelMode.CODE, 180, false);
    }

    /**
     * Dumps the routes as ASCII art text
     *
     * @param filter    to filter routes
     * @param nodeLabel what information to display in the nodes
     * @param nodeWidth the width in pixels of the node boxes
     */
    default String dumpRoutesAsAsciiArt(String filter, NodeLabelMode nodeLabel, int nodeWidth) {
        return dumpRoutesAsAsciiArt(filter, nodeLabel, nodeWidth, false);
    }

    /**
     * Dumps the routes as ASCII art or Unicode box-drawing text
     *
     * @param filter    to filter routes
     * @param nodeLabel what information to display in the nodes
     * @param nodeWidth the width in pixels of the node boxes
     * @param unicode   whether to use Unicode box-drawing characters
     */
    default String dumpRoutesAsAsciiArt(String filter, NodeLabelMode nodeLabel, int nodeWidth, boolean unicode) {
        throw new UnsupportedOperationException();
    }

    /**
     * Dumps the routes as ASCII art or Unicode box-drawing text
     *
     * @param filter    to filter routes
     * @param nodeLabel what information to display in the nodes
     * @param nodeWidth the width in pixels of the node boxes
     * @param unicode   whether to use Unicode box-drawing characters
     * @param errors    whether to draw the error handling of each route (its onException clauses, where its failures go
     *                  and where it is reached on error from) in a frame below its steps; otherwise only the steps of
     *                  the route are drawn
     *
     * @since           4.24
     */
    default String dumpRoutesAsAsciiArt(
            String filter, NodeLabelMode nodeLabel, int nodeWidth, boolean unicode, boolean errors) {
        return dumpRoutesAsAsciiArt(filter, nodeLabel, nodeWidth, unicode);
    }

    /**
     * Dumps the routes as ASCII art or Unicode box-drawing text, at a zoom level
     *
     * @param filter    to filter routes
     * @param nodeLabel what information to display in the nodes
     * @param nodeWidth the width in pixels of the node boxes
     * @param unicode   whether to use Unicode box-drawing characters
     * @param errors    whether to draw the error handling of each route in a frame below its steps
     * @param zoom      how much room a step takes
     * @param rows      with {@link Zoom#FIT}, the rows each route should fit in (0 for the default)
     *
     * @since           4.25
     */
    default String dumpRoutesAsAsciiArt(
            String filter, NodeLabelMode nodeLabel, int nodeWidth, boolean unicode, boolean errors, Zoom zoom, int rows) {
        return dumpRoutesAsAsciiArt(filter, nodeLabel, nodeWidth, unicode, errors);
    }

    /**
     * Dumps the route topology as a PNG file in the given folder
     *
     * @param theme    the coloring theme
     * @param external whether to include external systems (kafka, http, etc.)
     * @param folder   the folder to store the file
     *
     * @since          4.21
     */
    default void dumpTopologyToFolder(Theme theme, boolean external, File folder) throws IOException {
        throw new UnsupportedOperationException();
    }

    /**
     * Dumps the route topology as a PNG file in the given folder
     *
     * @param theme    the coloring theme
     * @param external whether to include external systems (kafka, http, etc.)
     * @param errors   whether to draw the routes reached only on error (such as the target of a dead letter channel) in
     *                 a frame below the other routes
     * @param folder   the folder to store the file
     *
     * @since          4.24
     */
    default void dumpTopologyToFolder(Theme theme, boolean external, boolean errors, File folder) throws IOException {
        dumpTopologyToFolder(theme, external, folder);
    }

    /**
     * Dumps the route topology as ASCII art or Unicode box-drawing text
     *
     * @param nodeWidth the width in pixels of the node boxes
     * @param unicode   whether to use Unicode box-drawing characters
     *
     * @since           4.21
     */
    default String dumpTopologyAsAsciiArt(int nodeWidth, boolean unicode) {
        return dumpTopologyAsAsciiArt(nodeWidth, unicode, false);
    }

    /**
     * Dumps the route topology as ASCII art or Unicode box-drawing text
     *
     * @param nodeWidth the width in pixels of the node boxes
     * @param unicode   whether to use Unicode box-drawing characters
     * @param external  whether to include external systems (kafka, http, etc.)
     *
     * @since           4.21
     */
    default String dumpTopologyAsAsciiArt(int nodeWidth, boolean unicode, boolean external) {
        throw new UnsupportedOperationException();
    }

    /**
     * Dumps the route topology as ASCII art or Unicode box-drawing text
     *
     * @param nodeWidth the width in pixels of the node boxes
     * @param unicode   whether to use Unicode box-drawing characters
     * @param external  whether to include external systems (kafka, http, etc.)
     * @param errors    whether to draw the routes reached only on error (such as the target of a dead letter channel)
     *                  in a frame below the other routes, with where their failures come from
     *
     * @since           4.24
     */
    default String dumpTopologyAsAsciiArt(int nodeWidth, boolean unicode, boolean external, boolean errors) {
        return dumpTopologyAsAsciiArt(nodeWidth, unicode, external);
    }

    /**
     * Dumps the route topology as ASCII art or Unicode box-drawing text, at a zoom level
     *
     * @param nodeWidth the width in pixels of the node boxes
     * @param unicode   whether to use Unicode box-drawing characters
     * @param external  whether to include external systems (kafka, http, etc.)
     * @param errors    whether to draw the routes reached only on error (such as the target of a dead letter channel)
     *                  in a frame below the other routes, with where their failures come from
     * @param zoom      how much room a route takes: a route is a name at {@link Zoom#BARE}, and {@link Zoom#OVERVIEW}
     *                  is drawn as bare
     * @param rows      with {@link Zoom#FIT}, the rows the topology should fit in (0 for the default)
     *
     * @since           4.25
     */
    default String dumpTopologyAsAsciiArt(
            int nodeWidth, boolean unicode, boolean external, boolean errors, Zoom zoom, int rows) {
        return dumpTopologyAsAsciiArt(nodeWidth, unicode, external, errors);
    }

    /**
     * Dumps the route topology as a PNG image
     *
     * @param theme     the coloring theme
     * @param metrics   whether to include live metric counters
     * @param nodeWidth the width in pixels of the node boxes
     * @param fontSize  the font size
     *
     * @since           4.21
     */
    default BufferedImage dumpTopologyAsImage(Theme theme, boolean metrics, int nodeWidth, int fontSize) {
        return dumpTopologyAsImage(theme, metrics, nodeWidth, fontSize, false);
    }

    /**
     * Dumps the route topology as a PNG image
     *
     * @param theme     the coloring theme
     * @param metrics   whether to include live metric counters
     * @param nodeWidth the width in pixels of the node boxes
     * @param fontSize  the font size
     * @param external  whether to include external systems (kafka, http, etc.)
     *
     * @since           4.21
     */
    default BufferedImage dumpTopologyAsImage(Theme theme, boolean metrics, int nodeWidth, int fontSize, boolean external) {
        throw new UnsupportedOperationException();
    }

    /**
     * Dumps the route topology as a PNG image
     *
     * @param theme     the coloring theme
     * @param metrics   whether to include live metric counters
     * @param nodeWidth the width in pixels of the node boxes
     * @param fontSize  the font size
     * @param external  whether to include external systems (kafka, http, etc.)
     * @param errors    whether to draw the routes reached only on error (such as the target of a dead letter channel)
     *                  in a frame below the other routes, with where their failures come from
     *
     * @since           4.24
     */
    default BufferedImage dumpTopologyAsImage(
            Theme theme, boolean metrics, int nodeWidth, int fontSize, boolean external, boolean errors) {
        return dumpTopologyAsImage(theme, metrics, nodeWidth, fontSize, external);
    }

}
