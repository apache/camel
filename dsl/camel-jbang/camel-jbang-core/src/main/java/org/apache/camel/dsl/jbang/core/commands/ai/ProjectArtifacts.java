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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.assist.ProjectRoutes;
import org.apache.camel.dsl.jbang.assist.RestContracts;
import org.apache.camel.tooling.model.ArtifactModel;
import org.apache.camel.tooling.model.DataFormatModel;
import org.apache.camel.tooling.model.LanguageModel;

/**
 * The Camel artifacts that the sources of a project use, such as {@code camel-kafka}: those of the components, data
 * formats, languages and DSLs of its route files, and those it names as a dependency of {@code camel run}. The files
 * are only read, nothing is run or downloaded, so what the application adds at runtime is not seen.
 */
public final class ProjectArtifacts {

    // camel:kafka, org.apache.camel:camel-kafka, org.apache.camel.springboot:camel-kafka-starter
    private static final Pattern DEPENDENCY
            = Pattern.compile("(?:\\bcamel:|\\borg\\.apache\\.camel[\\w.]*:camel-)([a-z0-9][\\w-]*)");
    private static final Pattern JSON_LIBRARY = Pattern.compile("(?i)\\blibrary\\W{1,4}(\\w+)|JsonLibrary\\.(\\w+)");

    private ProjectArtifacts() {
    }

    /**
     * The artifacts that the files under the directory use.
     *
     * @param dir     the directory of the project
     * @param catalog the catalog the components are looked up in
     */
    public static Set<String> of(Path dir, CamelCatalog catalog) {
        Map<String, String> routes = new LinkedHashMap<>();
        Set<String> answer = new TreeSet<>();
        for (Path p : AuthoringTools.projectFiles(dir)) {
            String rel = AuthoringTools.relativePath(dir, p);
            if (IntegrationSummary.FILE_NAME.equals(rel)) {
                continue;
            }
            String type = AuthoringTools.fileType(rel);
            String kind = AuthoringTools.fileKind(p, rel, type);
            if (!"route".equals(kind) && !"config".equals(kind)) {
                continue;
            }
            String content;
            try {
                content = Files.readString(p, StandardCharsets.UTF_8);
            } catch (IOException e) {
                // an unreadable file is left out
                continue;
            }
            content.lines().filter(l -> l.contains("//DEPS") || l.contains("camel.jbang.dependencies"))
                    .forEach(l -> dependencies(l, answer));
            if ("route".equals(kind)) {
                routes.put(rel, content);
            }
        }
        if (routes.isEmpty()) {
            return answer;
        }
        for (ProjectRoutes.Route r : ProjectOverview.analyze(dir, catalog).routes()) {
            if ("rest".equals(r.kind()) || RestContracts.KIND.equals(r.kind())) {
                answer.add("camel-rest");
            }
            if (RestContracts.KIND.equals(r.kind())) {
                answer.add("camel-rest-openapi");
            }
            endpoint(r.from(), catalog, answer);
            r.consumes().forEach(e -> endpoint(e, catalog, answer));
            r.produces().forEach(e -> endpoint(e, catalog, answer));
        }
        List<LanguageModel> languages = catalog.findLanguageNames().stream().map(catalog::languageModel).toList();
        List<DataFormatModel> dataFormats = catalog.findDataFormatNames().stream().map(catalog::dataFormatModel).toList();
        routes.forEach((file, content) -> {
            String type = AuthoringTools.fileType(file);
            if ("yaml".equals(type)) {
                answer.add("camel-yaml-dsl");
            } else if ("xml".equals(type)) {
                answer.add("camel-xml-io-dsl");
            }
            for (LanguageModel m : languages) {
                if (m != null && uses(content, type, m.getName())) {
                    add(m, answer);
                }
            }
            for (DataFormatModel m : dataFormats) {
                if (m != null && ("json".equals(m.getModelName())
                        ? uses(content, type, "json") && isLibrary(content, m.getName())
                        : uses(content, type, m.getModelName()) || uses(content, type, m.getName()))) {
                    add(m, answer);
                    // the catalog names the Jackson 3 line, and the project can be on the Jackson 2 line
                    if (m.getArtifactId() != null) {
                        answer.add(m.getArtifactId().replace("jackson3", "jackson"));
                    }
                }
            }
        });
        return answer;
    }

    /** The artifact of the dependency {@code groupId:artifactId}, without what the runtimes add to its name. */
    public static String artifactOf(String dependency) {
        String name = dependency.substring(dependency.lastIndexOf(':') + 1);
        if (name.startsWith("camel-quarkus-")) {
            name = "camel-" + name.substring("camel-quarkus-".length());
        }
        // camel-spring-boot-starter is camel-spring-boot, and camel-kafka-starter is camel-kafka
        return name.endsWith("-starter") ? name.substring(0, name.length() - "-starter".length()) : name;
    }

    private static void dependencies(String line, Set<String> answer) {
        Matcher m = DEPENDENCY.matcher(line);
        while (m.find()) {
            answer.add(artifactOf("camel-" + m.group(1)));
        }
    }

    private static void endpoint(ProjectRoutes.Endpoint e, CamelCatalog catalog, Set<String> answer) {
        if (e == null || e.scheme() == null || e.scheme().isBlank()) {
            return;
        }
        String scheme = e.scheme().toLowerCase(Locale.ROOT);
        ArtifactModel<?> model = catalog.componentModel(scheme);
        if (model != null) {
            add(model, answer);
        } else if (!e.dynamic()) {
            // a component this catalog does not have, such as a removed one, is most often in an artifact of its name
            answer.add("camel-" + scheme);
        }
    }

    private static void add(ArtifactModel<?> model, Set<String> answer) {
        if (model.getArtifactId() != null) {
            answer.add(model.getArtifactId());
        }
    }

    /** Whether the source has the language or data format: a key in YAML, an element in XML, a call in Java. */
    private static boolean uses(String content, String type, String name) {
        if (name == null) {
            return false;
        }
        String q = Pattern.quote(name);
        String regex = switch (type) {
            case "yaml" -> "(?m)^[\\s-]*" + q + ":(?:\\s|$)";
            case "xml" -> "<(?:\\w+:)?" + q + "[\\s/>]";
            case "java" -> "(?<![\\w\"])" + q + "\\(|language\\(\\s*\"" + q + "\"";
            default -> null;
        };
        return regex != null && Pattern.compile(regex).matcher(content).find();
    }

    /** Whether the json data format uses the library of the given data format: jackson when it names none. */
    private static boolean isLibrary(String content, String name) {
        Matcher m = JSON_LIBRARY.matcher(content);
        boolean named = false;
        while (m.find()) {
            named = true;
            if (name.equalsIgnoreCase(m.group(1) != null ? m.group(1) : m.group(2))) {
                return true;
            }
        }
        return !named && name.toLowerCase(Locale.ROOT).startsWith("jackson");
    }
}
