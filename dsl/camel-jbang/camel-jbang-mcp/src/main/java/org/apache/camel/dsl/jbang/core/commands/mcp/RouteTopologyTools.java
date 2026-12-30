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

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.commands.action.CamelRouteTopologyAction;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.common.SourceHelper;
import org.apache.camel.util.FileUtil;

/**
 * MCP Tool for drawing the topology of the routes of source files (non-running integration): how the routes call each
 * other and the external endpoints. Wraps the {@code camel cmd route-topology} jbang command, as
 * {@link RouteDiagramTools} wraps {@code camel cmd route-diagram}.
 */
@McpSecured
@ApplicationScoped
public class RouteTopologyTools {

    private static final Set<String> TEXT_THEMES = Set.of("ascii", "unicode");

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false),
          description = "Draw the topology of the routes of source files (YAML, XML, Java, ...), without running them: "
                        + "which routes call which (direct, seda, ...), the endpoints they share, and the external "
                        + "systems they consume from and produce to. For a running integration use "
                        + "camel_runtime_route_topology instead. "
                        + "Without a theme the topology is returned as JSON (the nodes and the edges between them), "
                        + "the most reliable form to reason about. For text themes (ascii, unicode) the topology is "
                        + "returned as text; use 'zoom' to draw a topology of many routes smaller, such as 'fit' for "
                        + "the most detailed level that fits in 'rows' rows. For image themes (light, dark, "
                        + "colorful, transparent) the PNG is written to disk and the absolute path is returned. "
                        + "Use 'errors' to also see the routes reached only on error (dead letter channels, "
                        + "onException) and where their failures come from.")
    public RouteTopologyResult camel_render_route_topology(
            @ToolArg(description = "The route source files (YAML, XML, Java, ...), absolute or relative paths separated "
                                   + "by commas, or a folder whose route files (.yaml, .xml, .java, not in sub folders) "
                                   + "are used") String sourceFiles,
            @ToolArg(description = "Optional output file. For image themes a PNG is written (a temporary file if not "
                                   + "specified); for text themes and JSON the topology is written to this file as well "
                                   + "as returned. A file that is already there is not replaced, unless it is a PNG "
                                   + "and the theme is an image theme, or overwrite is true.",
                     required = false) String outputFile,
            @ToolArg(description = "Not set (default) for the topology as JSON; 'ascii' (plain ASCII art) or 'unicode' "
                                   + "(box-drawing characters) for text; 'light', 'dark', 'colorful', 'transparent', or a "
                                   + "custom spec "
                                   + "like 'bg=#1e1e1e:from=#2e7d32:to=#1565c0' for a PNG image.",
                     required = false) String theme,
            @ToolArg(description = "Whether to include the external systems, such as Kafka or HTTP, the routes consume "
                                   + "from and produce to (default true)",
                     required = false) Boolean external,
            @ToolArg(description = "Whether to draw the error handling: the routes reached only on error in a frame of "
                                   + "their own below the routes, with where their failures come from (default false)",
                     required = false) Boolean errors,
            @ToolArg(description = "Whether to prefer the route description over the route id as the name of a route "
                                   + "(default false)",
                     required = false) Boolean description,
            @ToolArg(description = "With a text theme, how much room a route takes: 'detailed' (default, a box per "
                                   + "route), 'compact' (a box with one line of text), 'bare' (no boxes, a route is a "
                                   + "mark and its name) or 'fit' (the most detailed level in which the topology fits "
                                   + "'rows' rows)",
                     required = false) String zoom,
            @ToolArg(description = "With zoom 'fit', the rows the topology should fit in (default 40)",
                     required = false) Integer rows,
            @ToolArg(description = "Whether to ignore route loading and compilation errors (use with care)",
                     required = false) Boolean ignoreLoadingError,
            @ToolArg(description = DiagramOutputFile.OVERWRITE_DESC, required = false) Boolean overwrite) {

        List<String> files = resolveSourceFiles(sourceFiles);

        String text = DiagramOutputFile.textTheme(theme);
        String format = theme == null || theme.isBlank() ? "json" : text != null ? text : theme.toLowerCase(Locale.ROOT);
        boolean image = !"json".equals(format) && !TEXT_THEMES.contains(format);

        String resolvedOutput = null;
        try {
            if (outputFile != null && !outputFile.isBlank()) {
                resolvedOutput = DiagramOutputFile.resolve(outputFile, TEXT_THEMES.contains(format));
                DiagramOutputFile.checkReplace(Path.of(resolvedOutput), image, overwrite);
            } else if (image) {
                resolvedOutput = Files.createTempFile("camel-route-topology-", ".png").toAbsolutePath().toString();
            }
        } catch (IOException e) {
            throw new ToolCallException(
                    "Failed to resolve output file (" + e.getClass().getName() + "): " + e.getMessage(), null);
        }

        // headless rendering — required when running inside the MCP server
        System.setProperty("java.awt.headless", "true");

        SplitPrinter printer = new SplitPrinter();
        CamelRouteTopologyAction action = new CamelJBangMain().withPrinter(printer)
                .command(new CamelRouteTopologyAction());
        try {
            // the text and the JSON come back in the answer: the command writes a text file itself, and JSON here
            String commandOutput = image || TEXT_THEMES.contains(format) ? resolvedOutput : null;
            String commandTheme = "json".equals(format) ? null : image ? theme : format;
            int exit = action.renderSourceTopology(files, commandOutput, commandTheme,
                    external == null || external, errors != null && errors, description != null && description,
                    zoom, rows != null ? rows : 0, ignoreLoadingError != null && ignoreLoadingError);
            if (exit != 0) {
                return failure(exit, printer.diagnostics(), image ? resolvedOutput : null);
            }

            if (image) {
                File out = new File(resolvedOutput);
                if (!out.isFile() || out.length() == 0) {
                    return failure(exit, printer.diagnostics(), resolvedOutput);
                }
                return new RouteTopologyResult(
                        true, format, resolvedOutput, out.length(),
                        withNotes("Topology saved to: " + resolvedOutput, printer), null);
            }

            String content;
            if (resolvedOutput != null && TEXT_THEMES.contains(format)) {
                content = Files.readString(Path.of(resolvedOutput));
            } else {
                content = printer.output();
                if (resolvedOutput != null) {
                    Path out = Path.of(resolvedOutput);
                    if (out.getParent() != null) {
                        Files.createDirectories(out.getParent());
                    }
                    Files.writeString(out, content);
                }
            }
            String what = "json".equals(format) ? "Topology as JSON" : "Topology as " + format + " text";
            String message = resolvedOutput != null ? what + ", saved to: " + resolvedOutput : what;
            return new RouteTopologyResult(
                    true, format, resolvedOutput, content.length(),
                    withNotes(message, printer), content);
        } catch (CliException e) {
            // an expected failure, such as a source file without routes
            return failure(e.getExitCode(), e.getMessage(), image ? resolvedOutput : null);
        } catch (Exception e) {
            throw new ToolCallException(
                    "Failed to render route topology (" + e.getClass().getName() + "): " + e.getMessage(), null);
        }
    }

    /**
     * The route files: those given, separated by commas, or the route files of a folder, which the command does not
     * take itself.
     */
    static List<String> resolveSourceFiles(String sourceFiles) {
        if (sourceFiles == null || sourceFiles.isBlank()) {
            throw new ToolCallException("'sourceFiles' parameter is required", null);
        }
        List<String> answer = new ArrayList<>();
        for (String name : Arrays.stream(sourceFiles.split(",")).map(String::trim).filter(n -> !n.isEmpty()).toList()) {
            Path path = Path.of(name);
            if (Files.isDirectory(path)) {
                try (Stream<Path> children = Files.list(path)) {
                    List<String> routes = children.filter(Files::isRegularFile)
                            .filter(f -> SourceHelper.isAcceptedSourceFile(FileUtil.onlyExt(f.getFileName().toString(), true)))
                            .map(Path::toString).sorted().toList();
                    if (routes.isEmpty()) {
                        throw new ToolCallException("No route files (.yaml, .xml, .java) in folder: " + name, null);
                    }
                    answer.addAll(routes);
                } catch (IOException e) {
                    throw new ToolCallException("Failed to list folder: " + name + ": " + e.getMessage(), null);
                }
            } else if (Files.isRegularFile(path)) {
                answer.add(name);
            } else {
                throw new ToolCallException("Source file does not exist: " + name, null);
            }
        }
        if (answer.isEmpty()) {
            throw new ToolCallException("'sourceFiles' parameter is required", null);
        }
        return answer;
    }

    private static RouteTopologyResult failure(int exit, String why, String outputFile) {
        return new RouteTopologyResult(
                false, null, outputFile, 0L,
                "Failed to render route topology (exit code " + exit + "): " + why, null);
    }

    /** The message, followed by what the command printed, such as the parts of a Java route it could not read. */
    private static String withNotes(String message, SplitPrinter printer) {
        String notes = printer.diagnostics().lines()
                .filter(line -> !line.strip().startsWith("Diagram saved to: "))
                .reduce((a, b) -> a + "\n" + b).orElse("").strip();
        return notes.isEmpty() ? message : message + "\n" + notes;
    }

    /**
     * @param format     json, ascii, unicode, or the image theme
     * @param outputFile the file the topology is written to, if any
     * @param sizeBytes  the size of the image, or the length of the content
     * @param content    the topology as JSON or as text; null for an image
     */
    public record RouteTopologyResult(boolean success, String format, String outputFile, long sizeBytes, String message,
            String content) {
    }

    /**
     * What the command prints, apart from its diagnostics (the warnings, the errors, and where a file is saved), so the
     * JSON or text of the topology is the output alone.
     */
    static class SplitPrinter implements Printer {
        private final StringBuilder out = new StringBuilder();
        private final StringBuilder diag = new StringBuilder();

        @Override
        public void println() {
            out.append('\n');
        }

        @Override
        public void println(String line) {
            if (line != null && line.startsWith("Diagram saved to: ")) {
                diag.append(line).append('\n');
            } else {
                out.append(line).append('\n');
            }
        }

        @Override
        public void print(String output) {
            out.append(output);
        }

        @Override
        public void printf(String format, Object... args) {
            out.append(String.format(format, args));
        }

        @Override
        public void printDiagnostic(String line) {
            diag.append(line).append('\n');
        }

        String output() {
            // the first line of a text topology may start with spaces
            return out.toString().replaceFirst("^\\n+", "").stripTrailing();
        }

        String diagnostics() {
            return diag.toString().strip();
        }
    }
}
