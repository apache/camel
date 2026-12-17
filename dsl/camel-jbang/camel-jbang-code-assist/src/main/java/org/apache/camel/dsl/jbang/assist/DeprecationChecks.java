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
package org.apache.camel.dsl.jbang.assist;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

import org.apache.camel.LineNumberAware;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.tooling.model.BaseOptionModel;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.EipModel;

/**
 * What a route uses that is deprecated: a component, an endpoint option, an EIP or an option of an EIP, in a YAML, Java
 * or XML route. These are notes, not errors: the route still works, so they never keep a file from being written or
 * saved.
 */
public final class DeprecationChecks {

    /** The code of the diagnostics of the deprecated parts. */
    public static final String CODE = "deprecated";

    /** A deprecated part on a line: what to say, and the text of the line it is about. */
    private record Note(String message, String subject) {
    }

    private DeprecationChecks() {
    }

    /**
     * The deprecated parts of a route file, each "Line N: message", in the order of the lines. Empty for a file that is
     * not a YAML, Java or XML route.
     *
     * @param javaSources the Java sources of the project by path, for the constants of other classes; may be null
     */
    public static List<String> notes(
            String fileName, String content, CamelCatalog catalog, Map<String, Supplier<String>> javaSources) {
        return diagnostics(fileName, content, catalog, javaSources).stream().map(Diagnostic::format).toList();
    }

    /**
     * The deprecated parts of a route file as diagnostics of severity INFO and code {@code deprecated}, with the range
     * of the component, option or EIP name in its line, in the order of the lines. Empty for a file that is not a YAML,
     * Java or XML route.
     *
     * @param javaSources the Java sources of the project by path, for the constants of other classes; may be null
     */
    public static List<Diagnostic> diagnostics(
            String fileName, String content, CamelCatalog catalog, Map<String, Supplier<String>> javaSources) {
        if (fileName == null || content == null || catalog == null) {
            return List.of();
        }
        String name = fileName.toLowerCase(Locale.ROOT);
        Map<Integer, List<Note>> byLine = new TreeMap<>();
        if (name.endsWith(".yaml") || name.endsWith(".yml")) {
            yaml(byLine, content, catalog);
        } else {
            RouteModel model;
            try {
                model = RouteModel.read(fileName, content, catalog, javaSources);
            } catch (Exception e) {
                // a source that cannot be read has its errors from the other checks
                return List.of();
            }
            if (model == null) {
                return List.of();
            }
            for (RouteNodes.Node n : RouteNodes.of(model, catalog)) {
                if (n.kind() == RouteNodes.Kind.ENDPOINT && n.uri() != null) {
                    endpoint(byLine, catalog, n.uri().strip(), Math.max(0, n.line() - 1), Map.of());
                }
            }
            for (RouteDefinition route : model.routes()) {
                outputs(byLine, catalog, route.getOutputs());
            }
        }
        String[] lines = content.split("\n", -1);
        List<Diagnostic> answer = new ArrayList<>();
        byLine.forEach((line, notes) -> notes.forEach(n -> {
            Diagnostic d = new Diagnostic(line + 1, Diagnostic.Severity.INFO, CODE, n.message());
            answer.add(line < lines.length ? d.at(lines[line], n.subject()) : d);
        }));
        return answer;
    }

    /** The deprecated component and endpoint options of an endpoint uri with all its options. */
    static void endpoint(
            Map<Integer, List<Note>> notes, CamelCatalog catalog, String fullUri, int lineIdx,
            Map<String, Integer> optionLineMap) {
        if (fullUri == null || fullUri.isEmpty() || fullUri.startsWith("{{") || RouteModel.hasUnknownValue(fullUri)) {
            return;
        }
        int colon = fullUri.indexOf(':');
        String scheme = colon > 0 ? fullUri.substring(0, colon) : fullUri;
        ComponentModel cm;
        try {
            cm = catalog.componentModel(scheme);
        } catch (Exception e) {
            return;
        }
        if (cm == null) {
            return;
        }
        if (cm.isDeprecated()) {
            add(notes, lineIdx, "the " + scheme + " component is deprecated" + note(cm.getDeprecationNote()), scheme);
        }
        Map<String, String> given;
        try {
            given = catalog.endpointProperties(colon > 0 ? fullUri : fullUri + ":");
        } catch (Exception e) {
            // a uri the catalog cannot parse is reported by the endpoint checks
            return;
        }
        for (ComponentModel.EndpointOptionModel opt : cm.getEndpointOptions()) {
            if (opt.isDeprecated() && given.containsKey(opt.getName())) {
                int line = optionLineMap.getOrDefault(opt.getName(), lineIdx);
                add(notes, line, "the option " + opt.getName() + " of " + scheme + " is deprecated"
                                 + note(opt.getDeprecationNote()),
                        opt.getName());
            }
        }
    }

    /** The deprecated EIPs and EIP options of the steps of a Java or XML route, read into the model. */
    private static void outputs(Map<Integer, List<Note>> notes, CamelCatalog catalog, List<?> outputs) {
        if (outputs == null) {
            return;
        }
        for (Object o : outputs) {
            if (o instanceof ProcessorDefinition<?> p) {
                step(notes, catalog, p);
                outputs(notes, catalog, p.getOutputs());
            }
        }
    }

    private static void step(Map<Integer, List<Note>> notes, CamelCatalog catalog, ProcessorDefinition<?> p) {
        String eip = p.getShortName();
        EipModel model = eip != null ? catalog.eipModel(eip) : null;
        if (model == null) {
            return;
        }
        int lineIdx = p instanceof LineNumberAware lna && lna.getLineNumber() > 0 ? lna.getLineNumber() - 1 : 0;
        if (model.isDeprecated()) {
            add(notes, lineIdx, "the " + eip + " " + what(model) + " is deprecated" + note(model.getDeprecationNote()),
                    eip);
        }
        for (EipModel.EipOptionModel opt : model.getOptions()) {
            if (opt.isDeprecated() && isSet(p, opt)) {
                add(notes, lineIdx, deprecatedOption(eip, opt), opt.getName());
            }
        }
    }

    /** Whether the definition has a value for the option: its getter returns one. */
    private static boolean isSet(Object definition, BaseOptionModel opt) {
        String name = opt.getName();
        if (name == null || name.isEmpty()) {
            return false;
        }
        String getter = "get" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
        try {
            Method m = definition.getClass().getMethod(getter);
            return m.getParameterCount() == 0 && m.invoke(definition) != null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /**
     * The deprecated parts of a YAML route: the endpoints (with the options of their parameters: block) and the EIPs
     * and EIP options, read from the keys and their indentation.
     */
    private static void yaml(Map<Integer, List<Note>> notes, String content, CamelCatalog catalog) {
        EndpointChecks.forEachYamlEndpoint(content, catalog, new ArrayList<>(),
                (fullUri, rawLine, lineIdx, optionLineMap, eipName, consumerOnly, producerOnly, dynamicUri) -> endpoint(
                        notes, catalog, fullUri, lineIdx, optionLineMap));
        String[] lines = content.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String key = key(lines[i]);
            if (key == null) {
                continue;
            }
            EipModel eip = eipModel(catalog, key);
            if (eip != null && eip.isDeprecated()) {
                add(notes, i, "the " + key + " " + what(eip) + " is deprecated" + note(eip.getDeprecationNote()), key);
            }
            String parent = parentKey(lines, i);
            EipModel owner = parent != null ? eipModel(catalog, parent) : null;
            if (owner != null) {
                for (EipModel.EipOptionModel opt : owner.getOptions()) {
                    if (opt.isDeprecated() && key.equals(opt.getName())) {
                        add(notes, i, deprecatedOption(parent, opt), key);
                    }
                }
            }
        }
    }

    /** The key of a YAML line ({@code split:}, {@code - split:}), or null for a line with none. */
    static String key(String line) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) {
            return null;
        }
        if (trimmed.startsWith("- ")) {
            trimmed = trimmed.substring(2).trim();
        }
        int colon = trimmed.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        String key = trimmed.substring(0, colon).trim();
        return key.matches("[A-Za-z][\\w-]*") ? key : null;
    }

    /** The key of the mapping a YAML line is in: the first line above with less indentation. */
    private static String parentKey(String[] lines, int idx) {
        int indent = YamlLines.countLeadingSpaces(lines[idx]);
        for (int j = idx - 1; j >= 0; j--) {
            String prev = lines[j];
            if (prev.isBlank() || prev.trim().startsWith("#")) {
                continue;
            }
            if (YamlLines.countLeadingSpaces(prev) < indent) {
                return key(prev);
            }
        }
        return null;
    }

    private static EipModel eipModel(CamelCatalog catalog, String name) {
        try {
            return catalog.eipModel(name);
        } catch (Exception e) {
            return null;
        }
    }

    /** What a model of the catalog is: an EIP, or the language or data format an EIP evaluates or uses. */
    private static String what(EipModel model) {
        String label = model.getLabel() != null ? model.getLabel() : "";
        if (label.contains("language")) {
            return "language";
        }
        return label.contains("dataformat") ? "data format" : "EIP";
    }

    private static String deprecatedOption(String eip, BaseOptionModel opt) {
        return "the option " + opt.getName() + " of " + eip + " is deprecated" + note(opt.getDeprecationNote());
    }

    private static String note(String deprecationNote) {
        return deprecationNote != null && !deprecationNote.isBlank() ? ": " + deprecationNote.strip() : "";
    }

    private static void add(Map<Integer, List<Note>> notes, int lineIdx, String message, String subject) {
        List<Note> msgs = notes.computeIfAbsent(lineIdx, k -> new ArrayList<>());
        if (msgs.stream().noneMatch(n -> n.message().equals(message))) {
            msgs.add(new Note(message, subject));
        }
    }
}
