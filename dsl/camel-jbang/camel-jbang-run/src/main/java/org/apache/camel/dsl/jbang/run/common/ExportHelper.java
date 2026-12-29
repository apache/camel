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

package org.apache.camel.dsl.jbang.run.common;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.run.RunFiles;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StringHelper;

import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.JKUBE_MAVEN_PLUGIN_VERSION;

/**
 * Helper class provides export utilities for instance when copying files from temporary work folder to export directory
 * target.
 */
public final class ExportHelper {

    /**
     * The settings that the silent run writes in the work directory: the classified source files, the dependencies and
     * other details the export reads.
     */
    public static final String RUN_SETTINGS_FILE = "camel-jbang-run.properties";

    /**
     * The file that camel export writes in the directory it exports to, other than the current directory: a later
     * export may replace that directory (CAMEL-26912).
     */
    public static final String EXPORT_MARKER = ".camel-export";

    public static final int MAX_RESOURCE_DIR_FILES = 1000;

    private ExportHelper() {
        // prevent instantiation of utility class.
    }

    public static Path validateResourceDir(String dir) {
        Path path = Paths.get(dir).normalize();
        if (path.isAbsolute()) {
            throw new IllegalArgumentException("--resource-dirs only accepts relative paths: " + dir);
        }
        if (path.getFileName() != null && path.getFileName().toString().equals("..")) {
            throw new IllegalArgumentException(
                    "--resource-dirs path must end with a named directory, not '..': " + dir);
        }
        if (!Files.isDirectory(path)) {
            throw new IllegalArgumentException("--resource-dirs path is not a directory: " + dir);
        }
        return path;
    }

    /**
     * Where a file that camel export copies to the resources of the project (src/main/resources) is on the classpath of
     * the exported project: at the root, by its name, or, for a file in a resource directory (--resource-dir), with its
     * path from the name of that directory on, as the export keeps the structure of the directory
     * (../shared/schemas/api.yaml is schemas/api.yaml).
     *
     * @param  file         the file as given to the export
     * @param  resourceDirs the resource directories of the export, or null
     * @return              the location of the file on the classpath of the exported project
     */
    public static String exportedClasspathLocation(String file, List<String> resourceDirs) {
        Path filePath = Paths.get(file).normalize();
        if (resourceDirs != null) {
            for (String dir : resourceDirs) {
                Path dirPath = Paths.get(dir).normalize();
                if (dirPath.getFileName() != null && filePath.startsWith(dirPath) && !filePath.equals(dirPath)) {
                    return dirPath.getFileName().resolve(dirPath.relativize(filePath)).toString().replace('\\', '/');
                }
            }
        }
        return filePath.getFileName().toString();
    }

    public static List<Path> walkResourceDir(Path dirPath) throws IOException {
        try (Stream<Path> walk = Files.walk(dirPath)) {
            List<Path> files = walk.filter(Files::isRegularFile).toList();
            if (files.size() > MAX_RESOURCE_DIR_FILES) {
                throw new IllegalArgumentException(
                        "--resource-dirs directory contains " + files.size()
                                                   + " files which exceeds the limit of " + MAX_RESOURCE_DIR_FILES + ": "
                                                   + dirPath);
            }
            return files.stream().sorted(Comparator.comparing(Path::toString)).toList();
        }
    }

    /**
     * Replaces the files with those of the given directory that are exported: its (not hidden) files, and then the
     * routes and Java sources of its subfolders, which camel run loads too (CAMEL-28996). See
     * {@link #subfolderSources(Path)}.
     */
    public static void dirToFiles(String dir, List<String> files) {
        files.clear();
        boolean currentDir = Paths.get(dir).normalize().toString().isEmpty();
        String base = currentDir ? "" : FileUtil.stripTrailingSeparator(dir) + "/";
        try (Stream<Path> paths = Files.list(Paths.get(dir))) {
            paths.filter(p -> {
                try {
                    return Files.isRegularFile(p) && !isHidden(p);
                } catch (IOException e) {
                    return false;
                }
            })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .forEach(f -> files.add(base + f.getFileName()));
        } catch (IOException e) {
            // Ignore
        }
        subfolderSources(Paths.get(dir)).forEach(f -> files.add(base + f));
    }

    /**
     * The Camel routes (and other Camel DSL files) and Java sources in the subfolders of the directory of an
     * integration, sorted, by their path below the directory (with forward slashes).
     * <p>
     * Not those of a folder that is hidden, holds the build output (target), the tests (test), or is a Maven or Gradle
     * project of its own, such as an earlier export. When the directory is such a project itself, its src folder is
     * left out as well. Citrus tests are not run by an integration, in any folder.
     */
    public static List<String> subfolderSources(Path dir) {
        List<String> answer = new ArrayList<>();
        boolean project = isProject(dir);
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attrs) throws IOException {
                    if (folder.equals(dir)) {
                        return FileVisitResult.CONTINUE;
                    }
                    boolean top = dir.relativize(folder).getNameCount() == 1;
                    boolean skip = isHidden(folder) || isOtherFolder(dir, folder)
                            || top && project && "src".equals(folder.getFileName().toString());
                    return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (dir.relativize(file).getNameCount() > 1 && !isHidden(file) && isCamelSource(file)) {
                        answer.add(dir.relativize(file).toString().replace('\\', '/'));
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    // a folder that cannot be read has no routes to export
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // Ignore
        }
        answer.sort(Comparator.naturalOrder());
        return answer;
    }

    /**
     * Whether a directory, or one of its subfolders that is not left out, has Camel routes (or other Camel DSL files)
     * or Java sources.
     */
    public static boolean hasCamelSources(Path dir) {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        List<String> files = new ArrayList<>();
        dirToFiles(dir.toString(), files);
        return files.stream().anyMatch(f -> isCamelSource(Path.of(f)));
    }

    /**
     * Whether a subfolder of the directory of an integration is not part of it, for both camel run and camel export:
     * the build output (target), the tests (the test folder of the directory), or a Maven or Gradle project of its own,
     * such as an earlier export (CAMEL-29015).
     */
    private static boolean isOtherFolder(Path dir, Path folder) {
        String name = folder.getFileName().toString();
        return "target".equals(name) || "test".equals(name) && dir.relativize(folder).getNameCount() == 1
                || isProject(folder);
    }

    /**
     * Whether a file is in a subfolder that is not part of the integration of the directory, see
     * {@link #isOtherFolder(Path, Path)}.
     */
    public static boolean isInOtherFolder(Path dir, Path file) {
        for (Path folder = file.getParent(); folder != null && !folder.equals(dir); folder = folder.getParent()) {
            if (isOtherFolder(dir, folder)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The subfolders with a Maven or Gradle project of their own, such as an earlier export, sorted, by their path
     * below the directory (with forward slashes). A project inside another one, in target or in a hidden folder is not
     * listed.
     */
    public static List<String> subfolderProjects(Path dir) {
        List<String> answer = new ArrayList<>();
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attrs) throws IOException {
                    if (folder.equals(dir)) {
                        return FileVisitResult.CONTINUE;
                    }
                    if (isHidden(folder)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    if (isProject(folder)) {
                        answer.add(dir.relativize(folder).toString().replace('\\', '/'));
                    }
                    return isOtherFolder(dir, folder) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    // a folder that cannot be read has no routes
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // Ignore
        }
        answer.sort(Comparator.naturalOrder());
        return answer;
    }

    private static boolean isProject(Path dir) {
        return Stream.of("pom.xml", "build.gradle", "build.gradle.kts").anyMatch(f -> Files.exists(dir.resolve(f)));
    }

    /**
     * The Camel routes (and other Camel DSL files) and Java sources of the directory of an integration, by their path
     * below the directory (with forward slashes): first those of the directory itself, and then those of its
     * subfolders, see {@link #subfolderSources(Path)}.
     */
    public static List<String> camelSources(Path dir) {
        List<String> answer = new ArrayList<>();
        dirToFiles(dir.toString(), answer);
        return answer.stream().map(Path::of).filter(ExportHelper::isCamelSource)
                .map(f -> dir.normalize().relativize(f.normalize()).toString().replace('\\', '/')).toList();
    }

    private static boolean isCamelSource(Path file) {
        String ext = FileUtil.onlyExt(file.getFileName().toString(), true);
        if (!SourceHelper.isAcceptedSourceFile(ext) || !Files.isRegularFile(file) || RunFiles.isCitrusTest(file)) {
            return false;
        }
        try {
            return RunFiles.knownFile(file.toString());
        } catch (Exception e) {
            // not a file that can be read as a route
            return false;
        }
    }

    /**
     * Expands a local file name with a wildcard, such as {@code *} or {@code routes/*.yaml}, to the files it matches,
     * as a Unix shell does with {@code camel run *}. A shell that does not, such as the Windows command prompt, or a
     * quoted {@code '*'}, passes the wildcard on (CAMEL-26930). As in a shell, a hidden file matches only a wildcard
     * that starts with a dot, and the matches are sorted. A file with the {@code file:} prefix is expanded to the paths
     * without it. A wildcard in a folder name, a remote file and a file without wildcard are left as given. The list is
     * only modified when a wildcard was expanded, so a fixed-size list is fine when it has none.
     *
     * @param  files                 the files, which are completed in-place
     * @throws FileNotFoundException when a wildcard matches nothing
     * @throws IOException           when the folder of a wildcard cannot be listed
     */
    public static void expandWildcards(List<String> files) throws IOException {
        if (files == null || files.isEmpty()) {
            return;
        }
        boolean expandedAny = false;
        List<String> answer = new ArrayList<>();
        for (String file : files) {
            // a local file, also with file:, not a remote one; a single letter is a drive on Windows
            String path = PathUtils.withoutFilePrefix(file);
            boolean local = SourceScheme.getScheme(path) == null;
            String name = FileUtil.stripPath(path);
            String dir = wildcardFolder(file, path);
            boolean wildcard = local && (name.contains("*") || name.contains("?"))
                    && (dir == null || !dir.contains("*") && !dir.contains("?"));
            if (!wildcard) {
                answer.add(file);
                continue;
            }
            Path folder = Paths.get(dir != null ? dir : ".");
            List<String> matches = new ArrayList<>();
            if (Files.isDirectory(folder)) {
                PathMatcher matcher = folder.getFileSystem().getPathMatcher("glob:" + name);
                try (Stream<Path> list = Files.list(folder)) {
                    list.map(Path::getFileName)
                            .filter(p -> matcher.matches(p) && (name.startsWith(".") || !p.toString().startsWith(".")))
                            .map(p -> dir != null ? dir + "/" + p : p.toString())
                            .sorted()
                            .forEach(matches::add);
                } catch (IOException e) {
                    throw new IOException("Cannot list the files of " + folder + ": " + e.getMessage(), e);
                }
            }
            if (matches.isEmpty()) {
                throw new FileNotFoundException("No file matches: " + file);
            }
            answer.addAll(matches);
            expandedAny = true;
        }
        if (expandedAny) {
            files.clear();
            files.addAll(answer);
        }
    }

    private static String wildcardFolder(String file, String path) {
        String dir = FileUtil.onlyPath(path);
        if (dir != null && dir.contains("%") && file.startsWith("file:/")) {
            // the folder of a URI can be encoded: file:///work/my%20routes/*
            return PathUtils.withoutFilePrefix(FileUtil.onlyPath(file));
        }
        return dir;
    }

    /**
     * The line of a property in a properties file that is written in ISO-8859-1, escaped so the file is read back with
     * the same key and value (see {@link java.util.Properties#load(java.io.InputStream)}): a backslash, a tab, a new
     * line, and the other control characters, a leading space of the value, and a space, =, :, # and ! in the key. A
     * character beyond ISO-8859-1 is written as a Unicode escape. The other characters of the value are written as they
     * are, so the line stays readable: jdbc:mysql://localhost and not jdbc\:mysql\://localhost (CAMEL-26912).
     */
    public static String propertyLine(String key, String value) {
        StringBuilder sb = new StringBuilder();
        escapeProperty(sb, key, true);
        sb.append('=');
        escapeProperty(sb, value, false);
        return sb.toString();
    }

    private static void escapeProperty(StringBuilder sb, String text, boolean key) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\t' -> sb.append("\\t");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\f' -> sb.append("\\f");
                case ' ' -> sb.append(key || i == 0 ? "\\ " : " ");
                case '=', ':', '#', '!' -> sb.append(key ? "\\" + c : String.valueOf(c));
                default -> {
                    if (c < 0x20 || c > 0xff) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
    }

    /**
     * Whether the file or directory is hidden: its name starts with a dot, on every operating system, or the file
     * system says so. On Windows, {@link Files#isHidden(Path)} only checks the hidden attribute (CAMEL-28390).
     */
    private static boolean isHidden(Path path) throws IOException {
        return path.getFileName().toString().startsWith(".") || Files.isHidden(path);
    }

    /**
     * Whether the directory has files or directories that are not hidden. A directory that does not exist has none.
     */
    public static boolean hasVisibleFiles(Path dir) {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        try (Stream<Path> paths = Files.list(dir)) {
            return paths.anyMatch(p -> {
                try {
                    return !isHidden(p);
                } catch (IOException e) {
                    return true;
                }
            });
        } catch (IOException e) {
            return true;
        }
    }

    public static void cleanExportDir(String dir) {
        cleanExportDir(dir, true);
    }

    public static void cleanExportDir(String dir, boolean keepHidden) {
        Path targetPath = Paths.get(dir);
        if (!Files.exists(targetPath)) {
            return;
        }

        try (Stream<Path> paths = Files.list(targetPath)) {
            paths.forEach(path -> {
                try {
                    boolean isHidden = isHidden(path);
                    if (Files.isDirectory(path) && (!keepHidden || !isHidden)) {
                        PathUtils.deleteDirectory(path);
                    } else if (Files.isRegularFile(path) && (!keepHidden || !isHidden)) {
                        Files.deleteIfExists(path);
                    }
                } catch (IOException e) {
                    // Ignore
                }
            });
        } catch (IOException e) {
            // Ignore
        }
    }

    public static void safeCopy(
            ClassLoader classLoader, String scheme, Path source, Path target, boolean override)
            throws Exception {
        if ("classpath".equals(scheme)) {
            // in windows the source object contains the windows file separator
            // the getResourceAsStream cannot find the resource file inside the jar in this case
            // then we have to replace the windows file separator to unix style
            try (var ins = classLoader.getResourceAsStream(source.toString().replace("\\", "/"));
                 var outs = Files.newOutputStream(target)) {
                IOHelper.copy(ins, outs);
            }
        } else {
            safeCopy(source, target, override);
        }
    }

    public static void safeCopy(Path source, Path target, boolean override) throws Exception {
        if (!Files.exists(source)) {
            return;
        }

        if (Files.isDirectory(source)) {
            // flatten files if they are from a directory
            try (var stream = Files.list(source)) {
                stream.filter(Files::isRegularFile)
                        .forEach(child -> {
                            try {
                                safeCopy(child, target.resolve(child.getFileName()), override);
                            } catch (Exception e) {
                                throw new RuntimeException(e);
                            }
                        });
            }
            return;
        }

        if (!Files.exists(target)) {
            Files.copy(source, target);
        } else if (override) {
            Files.copy(source, target,
                    StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static void safeCopy(InputStream source, Path target) throws Exception {
        if (source == null) {
            return;
        }

        Path dir = target.getParent();
        if (!Files.exists(dir)) {
            Files.createDirectories(dir);
        }

        if (!Files.exists(target)) {
            Files.copy(source, target);
        }
    }

    public static String exportPackageName(String groupId, String artifactId, String packageName) {
        if ("false".equalsIgnoreCase(packageName)) {
            return null; // package names are turned off (we should use root package)
        }
        if (packageName != null) {
            return packageName; // use specific package name
        }

        // compute package name based on Maven GAV
        // for package name it must be in lower-case and alpha/numeric
        String s = groupId + "." + artifactId;
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toCharArray()) {
            if (ch == '.' || Character.isAlphabetic(ch) || Character.isDigit(ch)) {
                ch = Character.toLowerCase(ch);
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    /**
     * Keeps a single dependency per groupId:artifactId in the dependencies of a pom.xml, which may name an artifact
     * only once (Maven 3.10 onwards fails the build of a project that names one twice). Two dependencies with other
     * coordinates become the same artifact through the mapping of a runtime: {@code org.apache.camel:camel-console} and
     * {@code org.apache.camel.quarkus:camel-quarkus-console} are the same artifact of the Quarkus runtime. The first is
     * kept, in its position, except that a dependency with a version wins over one without: the mapping of a runtime
     * leaves the version of its own artifacts to the BOM, so the coordinates a user gave with a version survive it.
     */
    public static void removeDuplicateArtifacts(List<MavenGav> gavs) {
        Map<String, MavenGav> kept = new LinkedHashMap<>();
        for (MavenGav gav : gavs) {
            String ga = gav.getGroupId() + ":" + gav.getArtifactId();
            MavenGav existing = kept.get(ga);
            if (existing == null || (!hasVersion(existing) && hasVersion(gav))) {
                kept.put(ga, gav);
            }
        }
        gavs.clear();
        gavs.addAll(kept.values());
    }

    private static boolean hasVersion(MavenGav gav) {
        return gav.getVersion() != null && !gav.getVersion().isBlank();
    }

    public static Comparator<MavenGav> mavenGavComparator() {
        return new Comparator<MavenGav>() {
            @Override
            public int compare(MavenGav o1, MavenGav o2) {
                int r1 = rankGroupId(o1);
                int r2 = rankGroupId(o2);

                if (r1 > r2) {
                    return -1;
                } else if (r2 > r1) {
                    return 1;
                } else {
                    return o1.toString().compareTo(o2.toString());
                }
            }

            int rankGroupId(MavenGav o1) {
                String g1 = o1.getGroupId();
                if (g1 == null) {
                    return 0;
                }

                switch (g1) {
                    case "org.springframework.boot" -> {
                        return 30;
                    }
                    case "io.quarkus" -> {
                        return 30;
                    }
                    case "org.apache.camel.quarkus" -> {
                        String a1 = o1.getArtifactId();
                        // main/core/engine first
                        if ("camel-quarkus-core".equals(a1)) {
                            return 21;
                        }
                        return 20;
                    }
                    case "org.apache.camel.springboot" -> {
                        String a1 = o1.getArtifactId();
                        // main/core/engine first
                        if ("camel-spring-boot-starter".equals(a1)) {
                            return 21;
                        } else if ("camel-spring-boot-engine-starter".equals(a1)) {
                            return 22;
                        }
                        return 20;
                    }
                    case "org.apache.camel" -> {
                        String a1 = o1.getArtifactId();
                        // main/core/engine first
                        if ("camel-main".equals(a1)) {
                            return 11;
                        }
                        return 10;
                    }
                    case "org.apache.camel.kamelets" -> {
                        return 5;
                    }
                    default -> {
                        return 0;
                    }
                }
            }
        };
    }

    /**
     * Whether the directory is the current directory, or one that contains it, such as <tt>./</tt>, <tt>$PWD</tt> or
     * <tt>..</tt>: cleaning it before the export deletes the files of the project, so it is only cleaned with
     * --clean-dir.
     */
    public static boolean isCurrentDirOrParent(String dir) {
        Path path = Path.of(dir).toAbsolutePath().normalize();
        return Path.of("").toAbsolutePath().normalize().startsWith(path);
    }

    /**
     * The key=value properties of the given sources, where a later source overrides an earlier one.
     */
    public static Map<String, String> propertiesMap(Printer printer, String[]... propertySources) {
        Map<String, String> result = new LinkedHashMap<>();
        if (propertySources != null) {
            for (String[] props : Arrays.stream(propertySources).filter(Objects::nonNull).toList()) {
                for (String s : props) {
                    String[] kv = s.split("=", 2);
                    if (kv.length < 2) {
                        printer.printWarn("property '" + s + "' has a bad format (should be 'key=value'), skipping.");
                    } else {
                        result.put(kv[0], kv[1]);
                    }
                }
            }
        }
        return result;
    }

    /**
     * The given Maven build properties (prop=value) as properties.
     */
    public static Properties mapBuildProperties(List<String> buildProperties) {
        var answer = new Properties();
        buildProperties.stream()
                .filter(item -> !item.isEmpty())
                .map(item -> item.split("=", 2))
                .filter(toks -> toks.length == 2)
                .forEach(toks -> answer.setProperty(toks[0], toks[1]));
        return answer;
    }

    public static int httpManagementPort(Path settings) {
        try {
            List<String> lines = RuntimeUtil.loadPropertiesLines(settings);
            String port = lines.stream().filter(l -> l.startsWith("camel.management.port="))
                    .map(s -> StringHelper.after(s, "=")).findFirst().orElse("-1");
            return Integer.parseInt(port);
        } catch (Exception e) {
            // ignore
        }
        return -1;
    }

    public static String jkubeMavenPluginVersion(Path settings, Properties props) {
        String answer = null;
        if (props != null) {
            answer = props.getProperty(JKUBE_MAVEN_PLUGIN_VERSION);
        }
        if (answer == null) {
            try {
                List<String> lines = RuntimeUtil.loadPropertiesLines(settings);
                answer = lines.stream()
                        .filter(l -> l.startsWith(JKUBE_MAVEN_PLUGIN_VERSION + "=") || l.startsWith("jkube.version="))
                        .map(s -> StringHelper.after(s, "=")).findFirst().orElse(null);
            } catch (Exception e) {
                // ignore
            }
        }
        return answer != null ? answer : "1.20.0";
    }

    /**
     * The arguments of a command line typed as one text, such as <tt>--jvm-args</tt>: split at whitespace outside
     * double or single quotes, which are removed, and a backslash escapes the next character (outside single quotes).
     */
    public static List<String> splitArguments(String line) {
        List<String> answer = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean token = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote == 0 && Character.isWhitespace(c)) {
                if (token) {
                    answer.add(current.toString());
                    current.setLength(0);
                    token = false;
                }
            } else if (c == '\\' && quote != '\'' && i + 1 < line.length()) {
                current.append(line.charAt(++i));
                token = true;
            } else if ((c == '"' || c == '\'') && (quote == 0 || quote == c)) {
                quote = quote == 0 ? c : 0;
                token = true;
            } else {
                current.append(c);
                token = true;
            }
        }
        if (token) {
            answer.add(current.toString());
        }
        return answer;
    }
}
