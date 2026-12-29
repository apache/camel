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

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import io.quarkiverse.mcp.server.ToolCallException;

/**
 * The output file of camel_render_route_diagram and camel_render_route_topology (CAMEL-28885). Both tools are not
 * marked destructive, so the read-write access level offers them and a client may not ask first: they must not replace
 * a file by mistake, such as a route source given as outputFile. A file that is there is replaced only when the caller
 * says so, or when it is a PNG and the tool writes a PNG, as when a diagram is drawn again after a change.
 */
final class DiagramOutputFile {

    static final String OVERWRITE_DESC = "Whether to replace outputFile when it is already there (default false). "
                                         + "Without it, only a PNG image is replaced by a new image.";

    private static final byte[] PNG_SIGNATURE = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n' };

    private DiagramOutputFile() {
    }

    /**
     * The text theme, ascii or unicode, that the route-diagram and route-topology commands take the theme for, as they
     * compare it (ignoring case); null for an image theme or none.
     */
    static String textTheme(String theme) {
        if ("ascii".equalsIgnoreCase(theme)) {
            return "ascii";
        }
        return "unicode".equalsIgnoreCase(theme) ? "unicode" : null;
    }

    /**
     * The absolute path the tool writes to. The route-diagram and route-topology commands write a text diagram given a
     * .png name to the .txt file of that name, so that is the file to check and to read back.
     */
    static String resolve(String outputFile, boolean text) {
        String path = Path.of(outputFile).toAbsolutePath().toString();
        return text && path.endsWith(".png") ? path.substring(0, path.length() - 4) + ".txt" : path;
    }

    /**
     * Fails when the tool would replace a file it may not.
     *
     * @param output    the absolute path the tool writes to
     * @param image     whether the tool writes a PNG
     * @param overwrite the overwrite argument of the tool
     */
    static void checkReplace(Path output, boolean image, Boolean overwrite) {
        if (Files.isDirectory(output)) {
            throw new ToolCallException("outputFile is a folder: " + output + "; give the path of a file", null);
        }
        if (!Files.exists(output) || Boolean.TRUE.equals(overwrite) || image && isPng(output)) {
            return;
        }
        throw new ToolCallException(
                "outputFile is already there: " + output + (image ? ", and it is not a PNG image" : "")
                                    + "; nothing was written. Choose another file, or pass overwrite=true to replace it",
                null);
    }

    static boolean isPng(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return Arrays.equals(in.readNBytes(PNG_SIGNATURE.length), PNG_SIGNATURE);
        } catch (IOException e) {
            return false;
        }
    }
}
