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

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.apache.camel.util.FileUtil;

/**
 * Utility methods for working with Path and File objects.
 */
public final class PathUtils {

    private PathUtils() {
        // Utility class
    }

    /**
     * Delete a file if it exists.
     *
     * @param  path the path to delete
     * @return      true if the file was deleted, false otherwise
     */
    public static boolean deleteFile(Path path) {
        try {
            return Files.deleteIfExists(path);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Safely write text to a file, ignoring any exceptions.
     *
     * @param  text the text to write
     * @param  path the path to write to
     * @return      true if the write was successful, false otherwise
     */
    public static boolean writeTextSafely(String text, Path path) {
        try {
            Files.writeString(path, text);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Copy content from an InputStream to a Path.
     *
     * @param  input       the input stream to copy from
     * @param  target      the target path to copy to
     * @param  closeInput  whether to close the input stream after copying
     * @throws IOException if an I/O error occurs
     */
    public static void copyFromStream(InputStream input, Path target, boolean closeInput) throws IOException {
        try {
            // Ensure parent directories exist
            Path parent = target.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }

            // Copy the stream to the target path
            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            if (closeInput && input != null) {
                input.close();
            }
        }
    }

    /**
     * Delete a directory and all its contents.
     *
     * @param  directory the directory to delete
     * @return           true if the directory was deleted, false otherwise
     */
    public static boolean deleteDirectory(Path directory) {
        if (directory == null || !Files.exists(directory)) {
            return false;
        }

        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException e) {
                            // Ignore
                        }
                    });
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * The directory that is given as the only file, such as camel run . or camel run dirName, also with the file:
     * prefix.
     *
     * @param  files the files, as given by the user
     * @return       the directory without the prefix and trailing separators (but the root of a drive on Windows keeps
     *               one, as C: is the current directory of that drive), or null when the files are not a single local
     *               directory
     */
    public static String singleDirectory(List<String> files) {
        if (files == null || files.size() != 1) {
            return null;
        }
        String name = withoutTrailingSeparator(withoutFilePrefix(files.get(0)));
        try {
            return SourceScheme.getScheme(name) == null && Files.isDirectory(Path.of(name)) ? name : null;
        } catch (InvalidPathException e) {
            // such as a wildcard on Windows
            return null;
        }
    }

    /**
     * The path of a local file that is given with the file: prefix, such as file:routes, file:C:/work/routes or
     * file:///work/routes. The path of a URI is decoded (file:///work/my%20routes) when there is no such file as given.
     * A name without the prefix, or with nothing after it, is returned as given.
     */
    public static String withoutFilePrefix(String name) {
        if (!name.startsWith("file:")) {
            return name;
        }
        String path = name.substring("file:".length());
        if (path.startsWith("//")) {
            path = path.substring(2);
        }
        if (FileUtil.isWindows() && path.matches("/[A-Za-z]:.*")) {
            // file:///C:/work
            path = path.substring(1);
        }
        if (name.startsWith("file:/") && path.contains("%") && !exists(path)) {
            try {
                Path decoded = Path.of(URI.create(name));
                if (Files.exists(decoded)) {
                    return decoded.toString();
                }
            } catch (IllegalArgumentException e) {
                // not a URI of a local file
            }
        }
        return path.isEmpty() ? name : path;
    }

    /**
     * Replaces the files that are given with the file: prefix with their paths (see
     * {@link #withoutFilePrefix(String)}). A file with a wildcard is kept, as it is a resource pattern.
     */
    public static void removeFilePrefix(List<String> files) {
        if (files != null && files.stream().anyMatch(f -> !f.equals(localFile(f)))) {
            files.replaceAll(PathUtils::localFile);
        }
    }

    private static String localFile(String file) {
        String path = withoutFilePrefix(file);
        return path.contains("*") || path.contains("?") || SourceScheme.getScheme(path) != null ? file : path;
    }

    private static boolean exists(String path) {
        try {
            return Files.exists(Path.of(path));
        } catch (InvalidPathException e) {
            return false;
        }
    }

    static String withoutTrailingSeparator(String dir) {
        String name = FileUtil.stripTrailingSeparator(dir);
        boolean driveRoot = name.length() == 2 && name.charAt(1) == ':' && dir.length() > 2;
        return driveRoot ? dir.substring(0, 3) : name;
    }

    /**
     * Copy a directory and all its contents to another directory.
     *
     * @param  sourceDir   the source directory
     * @param  targetDir   the target directory
     * @throws IOException if an I/O error occurs
     */
    public static void copyDirectory(Path sourceDir, Path targetDir) throws IOException {
        if (!Files.exists(sourceDir) || !Files.isDirectory(sourceDir)) {
            return;
        }

        // Create target directory if it doesn't exist
        if (!Files.exists(targetDir)) {
            Files.createDirectories(targetDir);
        }

        // Copy all files and subdirectories
        try (Stream<Path> stream = Files.walk(sourceDir)) {
            stream.forEach(source -> {
                try {
                    Path target = targetDir.resolve(sourceDir.relativize(source));
                    if (Files.isDirectory(source)) {
                        if (!Files.exists(target)) {
                            Files.createDirectories(target);
                        }
                    } else {
                        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

}
