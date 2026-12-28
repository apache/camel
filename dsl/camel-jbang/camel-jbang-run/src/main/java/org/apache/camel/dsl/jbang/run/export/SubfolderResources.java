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
package org.apache.camel.dsl.jbang.run.export;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.apache.camel.dsl.jbang.run.RunFiles;

/**
 * The files in subfolders that the exported files refer to by their path, such as {@code map/x.groovy} in
 * {@code resource:classpath:map/x.groovy} or {@code api/openapi.yaml} in the specification of a contract-first rest.
 * camel run finds them below the directory of the integration, so the exported project must have them on its classpath
 * with that path (CAMEL-28975).
 * <p>
 * The files are found from the text of the exported files: what is written as a path and is a file below the directory.
 * The files found are read too, as an OpenAPI specification or a stylesheet can refer to others, relative to its own
 * folder.
 */
final class SubfolderResources {

    // what ends a path in a route, a properties file, a stylesheet, or a specification (types.yaml#/Hello)
    private static final Pattern DELIMITERS = Pattern.compile("[\\s\"'`<>{}()\\[\\],;?&#=|]+");
    private static final int MAX_SIZE = 5 * 1024 * 1024;

    private final Path dir;
    private final Map<String, Path> files = new TreeMap<>();
    // every path with a folder that the exported files refer to, whether it is a file below the directory or not
    private final Set<String> references = new HashSet<>();

    private SubfolderResources(Path dir) {
        this.dir = dir;
    }

    /**
     * Finds the files that the sources refer to.
     *
     * @param dir     the directory of the integration
     * @param sources the files that are exported
     */
    static SubfolderResources find(Path dir, Collection<Path> sources) {
        SubfolderResources answer = new SubfolderResources(dir);
        Deque<Path> queue = new ArrayDeque<>();
        for (Path source : sources) {
            // a source is exported without its folder, so only a path from the directory is meant in it
            queue.addAll(answer.read(source, null));
        }
        Set<Path> seen = new HashSet<>();
        while (!queue.isEmpty()) {
            Path path = queue.poll();
            if (seen.add(path)) {
                queue.addAll(answer.read(dir.resolve(path), path.getParent()));
            }
        }
        return answer;
    }

    /**
     * The files found, by their path below the directory (with forward slashes), which is their path on the classpath.
     */
    Map<String, Path> files() {
        return Collections.unmodifiableMap(files);
    }

    /**
     * The path on the classpath of a file given to the export, when the exported files refer to it by a path with a
     * folder: the file {@code app/map/x.groovy} is {@code map/x.groovy} when that is how a route refers to it.
     *
     * @return the path, or null when the exported files do not refer to the file with a folder
     */
    String classpathLocation(Path file) {
        Path path = file.normalize();
        for (int i = 0; i < path.getNameCount() - 1; i++) {
            String name = path.subpath(i, path.getNameCount()).toString().replace('\\', '/');
            if (references.contains(name)) {
                return name;
            }
        }
        // a specification refers to it relative to its own folder
        Path absolute = file.toAbsolutePath().normalize();
        return files.entrySet().stream()
                .filter(e -> e.getValue().toAbsolutePath().normalize().equals(absolute))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    /**
     * Reads what a file refers to.
     *
     * @param  folder the folder that a path in the file can be relative to, or null for only the directory
     * @return        the files found, by their path below the directory
     */
    private Set<Path> read(Path file, Path folder) {
        Set<Path> found = new HashSet<>();
        for (String line : content(file).split("\\R")) {
            String text = line.strip();
            // skip comments, and the options of the CLI, which are not for the exported project
            if (text.startsWith("#") || text.startsWith("//") || text.startsWith("camel.jbang.")) {
                continue;
            }
            for (String word : DELIMITERS.split(text)) {
                addModule(word, found);
                // resource:classpath:map/x.groovy, but file:map/x.txt is not read from the classpath
                String scheme = word.contains(":") ? word.substring(0, word.lastIndexOf(':')) : "";
                String name = word.substring(word.lastIndexOf(':') + 1);
                if (name.isEmpty() || name.startsWith("/")) {
                    continue;
                }
                try {
                    Path path = Path.of(name).normalize();
                    if (path.getNameCount() > 1 && !path.startsWith("..")) {
                        references.add(path.toString().replace('\\', '/'));
                        if (!scheme.equals("file") && !scheme.endsWith(":file")) {
                            add(path, found);
                        }
                    }
                    if (folder != null) {
                        add(folder.resolve(name).normalize(), found);
                    }
                } catch (InvalidPathException e) {
                    // not a path
                }
            }
        }
        return found;
    }

    /**
     * The file of a DataWeave module: {@code modules/Text.dwl} for {@code import truncate from modules::Text} and for
     * {@code modules::Text::truncate(...)}. A module is found from the root of the classpath.
     */
    private void addModule(String word, Set<Path> found) {
        for (String module = word; module.contains("::"); module = module.substring(0, module.lastIndexOf("::"))) {
            try {
                Path path = Path.of(module.replace("::", "/") + ".dwl").normalize();
                if (!path.isAbsolute()) {
                    if (path.getNameCount() > 1 && Files.isRegularFile(dir.resolve(path))) {
                        references.add(path.toString().replace('\\', '/'));
                    }
                    add(path, found);
                }
            } catch (InvalidPathException e) {
                // not a module
            }
        }
    }

    private void add(Path path, Set<Path> found) {
        if (path.getNameCount() < 2 || path.startsWith("..")) {
            // a file of the directory itself is exported as the other files
            return;
        }
        for (Path name : path) {
            if (name.toString().startsWith(".")) {
                return;
            }
        }
        Path file = dir.resolve(path);
        if (isResource(path.getFileName().toString()) && Files.isRegularFile(file)) {
            files.put(path.toString().replace('\\', '/'), file);
            found.add(path);
        }
    }

    /**
     * Whether the file is for the classpath, and not a source, a library, or a private key.
     */
    private static boolean isResource(String name) {
        return !name.endsWith(".java") && !name.endsWith(".jar") && !name.endsWith(".kamelet.yaml")
                && !RunFiles.isScriptFile(name) && !RunFiles.isTlsFile(name) && !RunFiles.isJKubeFile(name);
    }

    private static String content(Path file) {
        String name = file.getFileName() != null ? file.getFileName().toString() : "";
        if (RunFiles.isReadmeFile(name) || name.endsWith(".md") || name.endsWith(".adoc")) {
            // documentation can name any file of the integration, such as its tests
            return "";
        }
        try {
            if (Files.isRegularFile(file) && Files.size(file) <= MAX_SIZE) {
                return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            // ignore: the file is copied as is
        }
        return "";
    }
}
