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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.dsl.jbang.core.commands.RouteDslConverter;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Writes the steps of the Transform tab into the route the message came from (Ctrl+S, CAMEL-28613): the steps become
 * route steps (unmarshal, setBody with the script, marshal) in the DSL of the route file, placed before the step the
 * message was at, with its indentation. The steps are first made into a small route that the YAML DSL reads (which
 * checks the names and options of the data formats), and then written in the DSL of the file by Camel's own model
 * writers ({@link RouteDslConverter}), so they read as the rest of the route.
 */
final class TransformRoute {

    /** The route the steps are made into, only to write them in a DSL. */
    private static final String FROM = "direct:transform";

    private TransformRoute() {
    }

    /**
     * Where a message was in a route: the step it was at, by its location (the file and line of the step).
     *
     * @param location  the file and line of the step, as the integration gives it ({@code orders.camel.yaml:12})
     * @param atFrom    whether the message was at the from of the route, before which nothing can be placed
     * @param directory the folder the integration runs in, which a relative file is in, or null when not known
     */
    record Place(String location, String routeId, String nodeId, boolean atFrom, String directory) {

        Place withDirectory(String dir) {
            return new Place(location, routeId, nodeId, atFrom, dir);
        }

        /** The file of the step, without a scheme ({@code file:}) and line. */
        String fileName() {
            String loc = withoutScheme(location);
            int colon = loc.lastIndexOf(':');
            return colon > 0 && lineOf(loc) > 0 ? loc.substring(0, colon) : loc;
        }

        /** The line of the step in its file, or -1 when the location has none. */
        int line() {
            return lineOf(withoutScheme(location));
        }

        private static String withoutScheme(String location) {
            String loc = location == null ? "" : location.strip();
            for (String scheme : List.of("file:", "classpath:")) {
                if (loc.startsWith(scheme)) {
                    return loc.substring(scheme.length());
                }
            }
            return loc;
        }

        private static int lineOf(String loc) {
            int colon = loc.lastIndexOf(':');
            if (colon < 0) {
                return -1;
            }
            try {
                return Integer.parseInt(loc.substring(colon + 1));
            } catch (NumberFormatException e) {
                return -1;
            }
        }
    }

    /**
     * What Ctrl+S writes: the file, its text now and with the steps placed in it.
     *
     * @param line  the line of the step the steps are placed before
     * @param count how many route steps are written
     */
    record Change(Path file, String before, String after, int line, int count) {
    }

    /**
     * The change that places the steps before the step of the message in its route file.
     *
     * @throws IllegalArgumentException with what to do, when the steps cannot be placed there
     * @throws IOException              when the file cannot be read
     */
    static Change change(Place place, List<TransformRun.Step> steps) throws IOException {
        if (place.atFrom()) {
            throw new IllegalArgumentException(
                    "The message is at the from of the route: take it at a step (t on the next step in History),"
                                               + " to place the steps before that step");
        }
        if (place.location() == null || place.location().isBlank() || place.line() <= 0) {
            throw new IllegalArgumentException(
                    "The integration does not say where " + place.nodeId() + " is in its source: run it with"
                                               + " camel run, which gives the line of each step");
        }
        Path file = fileOf(place);
        String format = RouteDslConverter.formatOf(file.getFileName().toString());
        if (format == null) {
            throw new IllegalArgumentException(file.getFileName() + " is no YAML, XML or Java route file");
        }
        List<TransformRun.Step> toWrite = steps.stream().filter(s -> !s.isEmpty()).toList();
        if (toWrite.isEmpty()) {
            throw new IllegalArgumentException("The steps have no script: there is nothing to write");
        }
        String before = Files.readString(file, StandardCharsets.UTF_8);
        String after = insert(before, place.line(), stepLines(toWrite, format), format, file.getFileName().toString());
        return new Change(file, before, after, place.line(), toWrite.size());
    }

    /** The route file of the place: relative to the folder of the integration, or a Java class by its name. */
    static Path fileOf(Place place) {
        String name = place.fileName();
        Path dir = place.directory() != null ? Path.of(place.directory()) : Path.of(".");
        List<Path> candidates = new ArrayList<>();
        Path path = Path.of(name);
        candidates.add(path.isAbsolute() ? path : dir.resolve(name));
        if (!name.contains(".")) {
            // a Java route is located by its class name
            candidates.add(dir.resolve(name + ".java"));
        } else if (!name.endsWith(".java") && !name.endsWith(".yaml") && !name.endsWith(".yml")
                && !name.endsWith(".xml")) {
            // org.acme.MyRoute: the class in its package folder, or next to the integration
            candidates.add(dir.resolve(name.replace('.', '/') + ".java"));
            candidates.add(dir.resolve(name.substring(name.lastIndexOf('.') + 1) + ".java"));
        }
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                if (!Files.isWritable(candidate)) {
                    throw new IllegalArgumentException(candidate + " cannot be written");
                }
                return candidate;
            }
        }
        throw new IllegalArgumentException(
                "Cannot find " + name + " in " + dir.toAbsolutePath().normalize()
                                           + ": the steps are written into the source file of the route");
    }

    /**
     * The steps as a route that the YAML DSL reads: unmarshal and marshal with the data format and its options, and
     * setBody with the expression of a script. JSON, which YAML reads as well, so the scripts need no quoting.
     */
    static String routeOf(List<TransformRun.Step> steps) {
        JsonArray list = new JsonArray();
        for (TransformRun.Step step : steps) {
            JsonObject jo = new JsonObject();
            if (step.isDataFormat()) {
                TransformRun.DataFormatSpec spec = TransformRun.DataFormatSpec.parse(step.script());
                Map<String, Object> options = new LinkedHashMap<>();
                spec.options().forEach((k, v) -> options.put(k, String.valueOf(v)));
                jo.put(step.kind(), new JsonObject(Map.of(spec.name(), new JsonObject(options))));
            } else {
                JsonObject language = new JsonObject(Map.of(step.kind(), new JsonObject(Map.of("expression", step.script()))));
                jo.put("setBody", new JsonObject(Map.of("expression", language)));
            }
            list.add(jo);
        }
        JsonObject from = new JsonObject();
        from.put("uri", FROM);
        from.put("steps", list);
        JsonObject route = new JsonObject();
        route.put("from", from);
        JsonArray root = new JsonArray();
        root.add(new JsonObject(Map.of("route", route)));
        return Jsoner.serialize(root);
    }

    /**
     * The steps in the DSL of the route file (yaml, xml or java), as Camel's model writers write them, without the
     * indentation of the route they are written in.
     *
     * @throws IllegalArgumentException when the steps do not load as a route (an unknown data format or option)
     */
    static List<String> stepLines(List<TransformRun.Step> steps, String format) {
        String yaml = routeOf(steps);
        RouteDslConverter.Result xml = RouteDslConverter.convert("transform.camel.yaml", yaml, "xml", Map.of());
        if (!xml.converted()) {
            throw new IllegalArgumentException("The steps cannot be written: " + xml.refused());
        }
        String content = xml.content();
        if (!"xml".equals(format)) {
            RouteDslConverter.Result out = RouteDslConverter.convert("transform.camel.xml", content, format, Map.of());
            if (!out.converted()) {
                throw new IllegalArgumentException("The steps cannot be written in " + format + ": " + out.refused());
            }
            content = out.content();
        }
        List<String> lines = content.lines().toList();
        List<String> body = switch (format) {
            case "yaml" -> yamlSteps(lines);
            case "java" -> javaSteps(lines);
            default -> xmlSteps(lines);
        };
        return dedent(body);
    }

    /** The lines below {@code steps:} of the route. */
    private static List<String> yamlSteps(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).strip().equals("steps:")) {
                int indent = indentOf(lines.get(i));
                List<String> answer = new ArrayList<>();
                for (String line : lines.subList(i + 1, lines.size())) {
                    if (!line.isBlank() && indentOf(line) < indent) {
                        break;
                    }
                    answer.add(line);
                }
                return answer;
            }
        }
        return List.of();
    }

    /** The lines between the from and the end of the route. */
    private static List<String> xmlSteps(List<String> lines) {
        List<String> answer = new ArrayList<>();
        boolean in = false;
        for (String line : lines) {
            String text = line.strip();
            if (text.startsWith("<from ")) {
                in = true;
            } else if (text.equals("</route>")) {
                break;
            } else if (in) {
                answer.add(line);
            }
        }
        return answer;
    }

    /** The lines of the chain after the from, without the semicolon that ends the route. */
    private static List<String> javaSteps(List<String> lines) {
        List<String> answer = new ArrayList<>();
        boolean in = false;
        for (String line : lines) {
            String text = line.strip();
            if (text.startsWith("from(\"" + FROM + "\")")) {
                in = true;
            } else if (in) {
                if (text.endsWith(";")) {
                    answer.add(line.substring(0, line.lastIndexOf(';')));
                    break;
                }
                answer.add(line);
            }
        }
        return answer;
    }

    private static List<String> dedent(List<String> lines) {
        int min = lines.stream().filter(l -> !l.isBlank()).mapToInt(TransformRoute::indentOf).min().orElse(0);
        return lines.stream().map(l -> l.isBlank() ? "" : l.substring(min)).toList();
    }

    static int indentOf(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == ' ') {
            i++;
        }
        return i;
    }

    /**
     * The content with the step lines placed before the line, with the indentation of that line: the line must be the
     * start of a step ({@code - } in YAML, an element in XML, {@code .} of the chain in Java).
     */
    static String insert(String content, int line, List<String> stepLines, String format, String fileName) {
        List<String> lines = new ArrayList<>(content.lines().toList());
        if (line < 1 || line > lines.size()) {
            throw new IllegalArgumentException(
                    fileName + " has no line " + line + ": it changed since the integration loaded it");
        }
        String target = lines.get(line - 1);
        String text = target.strip();
        boolean step = switch (format) {
            case "yaml" -> text.startsWith("- ");
            case "java" -> text.startsWith(".");
            default -> text.startsWith("<") && !text.startsWith("</");
        };
        if (!step) {
            throw new IllegalArgumentException(
                    "Line " + line + " of " + fileName + " is no start of a step (" + TuiHelper.truncate(text, 40)
                                               + "): place the steps by hand, or put that step on a line of its own");
        }
        String indent = target.substring(0, indentOf(target));
        List<String> placed = new ArrayList<>();
        for (String s : stepLines) {
            placed.add(s.isEmpty() ? "" : indent + s);
        }
        lines.addAll(line - 1, placed);
        String answer = String.join("\n", lines);
        return content.endsWith("\n") ? answer + "\n" : answer;
    }
}
