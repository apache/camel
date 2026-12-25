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
package org.apache.camel.dsl.jbang.core.commands;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.apache.camel.util.FileUtil;

/**
 * The files camel transform route writes to its output, a file or a directory, to say which files it wrote
 * (CAMEL-20858). When the routes run to transform them, the route dumper of that run writes the files, so the files of
 * the output are compared before and after.
 */
final class TransformedFiles {

    /** A file written, and whether it was there before (and is overwritten). */
    record Written(Path file, boolean overwritten) {
    }

    private final Path output;
    private final Map<Path, FileTime> before;
    private final long start;

    private TransformedFiles(Path output, Map<Path, FileTime> before, long start) {
        this.output = output;
        this.before = before;
        this.start = start;
    }

    /** The files of the output before the routes are written to it. */
    static TransformedFiles before(Path output) throws IOException {
        // a file system may keep the time of a change in whole seconds
        long start = System.currentTimeMillis() / 1000 * 1000;
        return new TransformedFiles(output, list(output), start);
    }

    /** The files of the output that are written since {@link #before(Path)}. */
    List<Written> written() throws IOException {
        List<Written> answer = new ArrayList<>();
        for (Map.Entry<Path, FileTime> e : list(output).entrySet()) {
            FileTime was = before.get(e.getKey());
            if (was == null || !was.equals(e.getValue()) || e.getValue().toMillis() >= start) {
                answer.add(new Written(e.getKey(), was != null));
            }
        }
        return answer;
    }

    /**
     * The line that says a file is written: with the source files it is transformed from, which are the files with its
     * name (as the route dumper names a file after its source), or all of them when the output is one file.
     */
    String message(List<String> sources, Written written) {
        List<String> from = new ArrayList<>();
        if (Files.isDirectory(output)) {
            String name = FileUtil.onlyName(written.file().getFileName().toString(), true);
            for (String source : sources) {
                if (name.equals(FileUtil.onlyName(source, true))) {
                    from.add(source);
                }
            }
        } else {
            from.addAll(sources);
        }
        if (from.isEmpty()) {
            return written(written.file(), written.overwritten());
        }
        return transformed(String.join(", ", from), written.file(), written.overwritten());
    }

    /** The line that says the file is transformed from the source files. */
    static String transformed(String sources, Path file, boolean overwritten) {
        return "Transformed: " + sources + " -> " + file + (overwritten ? " (overwritten)" : "");
    }

    private static String written(Path file, boolean overwritten) {
        return "Written: " + file + (overwritten ? " (overwritten)" : "");
    }

    private static Map<Path, FileTime> list(Path output) throws IOException {
        Map<Path, FileTime> files = new TreeMap<>();
        if (Files.isDirectory(output)) {
            try (Stream<Path> stream = Files.list(output)) {
                for (Path file : stream.filter(Files::isRegularFile).toList()) {
                    files.put(file, Files.getLastModifiedTime(file));
                }
            }
        } else if (Files.isRegularFile(output)) {
            files.put(output, Files.getLastModifiedTime(output));
        }
        return files;
    }
}
