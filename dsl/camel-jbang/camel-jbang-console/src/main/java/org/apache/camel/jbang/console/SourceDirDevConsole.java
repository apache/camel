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
package org.apache.camel.jbang.console;

import java.io.LineNumberReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.camel.Exchange;
import org.apache.camel.impl.console.ConsoleHelper;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.RouteOnDemandReloadStrategy;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "source-dir", group = "camel-jbang", displayName = "Source Directory",
            description = "Lists the files of the source directory of camel run --source-dir, with their size and last modified time, and optionally their content")
public class SourceDirDevConsole extends AbstractDevConsole {

    /**
     * Whether to include the content of each file, line by line
     */
    @Metadata(label = "query", description = "Whether to include the content of each file, line by line",
              javaType = "java.lang.Boolean")
    public static final String SOURCE = "source";

    public record FileEntry(
            @Metadata(description = "The file name") String name,
            @Metadata(description = "The file size in bytes") long size,
            @Metadata(description = "Epoch time in milliseconds of the last modification") long lastModified,
            @Metadata(description = "The source code lines (only present when requested and available)") List<Object> code) {
    }

    public record Response(
            @Metadata(description = "The source directory (only present when camel run uses --source-dir)") String dir,
            @Metadata(description = "The files in the source directory (only present when the directory is not empty)") List<FileEntry> files) {
    }

    public SourceDirDevConsole() {
        super("camel-jbang", "source-dir", "Source Directory",
              "Lists the files of the source directory of camel run --source-dir, with their size and last modified time, and optionally their content");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        String path = (String) options.get(Exchange.HTTP_PATH);
        String subPath = path != null ? StringHelper.after(path, "/") : null;
        boolean source = optionBoolean(options, SOURCE, false);

        final StringBuilder sb = new StringBuilder();

        RouteOnDemandReloadStrategy reload = getCamelContext().hasService(RouteOnDemandReloadStrategy.class);
        if (reload != null) {
            sb.append(String.format("Directory: %s%n", reload.getFolder()));
            // list files in this directory
            Path dir = Paths.get(reload.getFolder());
            if (Files.exists(dir) && Files.isDirectory(dir)) {
                try (Stream<Path> streams = Files.list(dir)) {
                    List<Path> files = streams.collect(Collectors.toList());
                    if (!files.isEmpty()) {
                        sb.append("Files:\n");
                        // sort files by name (ignore case)
                        files.sort((o1, o2) -> o1.getFileName().toString().compareToIgnoreCase(o2.getFileName().toString()));
                        for (Path f : files) {
                            String fileName = f.getFileName().toString();
                            boolean skip = fileName.startsWith(".") || Files.isHidden(f);
                            if (skip) {
                                continue;
                            }
                            boolean match = subPath == null || fileName.startsWith(subPath) || fileName.endsWith(subPath)
                                    || PatternHelper.matchPattern(fileName, subPath);
                            if (match) {
                                long size = Files.size(f);
                                long ts = Files.getLastModifiedTime(f).toMillis();
                                String age = ts > 0 ? TimeUtils.printSince(ts) : "n/a";
                                sb.append(String.format("    %s (size: %d age: %s)%n", fileName, size, age));
                                if (source) {
                                    StringBuilder code = new StringBuilder();
                                    try (Reader fileReader = Files.newBufferedReader(f, StandardCharsets.UTF_8);
                                         LineNumberReader reader = new LineNumberReader(fileReader)) {
                                        int i = 0;
                                        String t;
                                        do {
                                            t = reader.readLine();
                                            if (t != null) {
                                                i++;
                                                code.append(String.format("%n    #%s %s", i, t));
                                            }
                                        } while (t != null);
                                    } catch (Exception e) {
                                        // ignore
                                    }
                                    if (!code.isEmpty()) {
                                        sb.append("    ").append("-".repeat(40));
                                        sb.append(code);
                                        sb.append("\n\n");
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    // ignore
                }
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String path = (String) options.get(Exchange.HTTP_PATH);
        String subPath = path != null ? StringHelper.after(path, "/") : null;
        boolean source = optionBoolean(options, SOURCE, false);

        String dir = null;
        List<FileEntry> files = null;

        RouteOnDemandReloadStrategy reload = getCamelContext().hasService(RouteOnDemandReloadStrategy.class);
        if (reload != null) {
            dir = reload.getFolder();
            // list files in this directory
            Path dirPath = Paths.get(reload.getFolder());
            if (Files.exists(dirPath) && Files.isDirectory(dirPath)) {
                try (Stream<Path> streams = Files.list(dirPath)) {
                    List<Path> paths = streams.collect(Collectors.toList());
                    if (!paths.isEmpty()) {
                        // sort files by name (ignore case)
                        paths.sort((o1, o2) -> o1.getFileName().toString().compareToIgnoreCase(o2.getFileName().toString()));
                        files = new ArrayList<>();
                        for (Path f : paths) {
                            String fileName = f.getFileName().toString();
                            boolean skip = fileName.startsWith(".") || Files.isHidden(f);
                            if (skip) {
                                continue;
                            }
                            boolean match = subPath == null || fileName.startsWith(subPath) || fileName.endsWith(subPath)
                                    || PatternHelper.matchPattern(fileName, subPath);
                            if (match) {
                                List<Object> code = null;
                                if (source) {
                                    try (Reader fileReader = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                                        JsonArray codeArr = ConsoleHelper.loadSourceAsJson(fileReader, null);
                                        if (codeArr != null) {
                                            code = codeArr;
                                        }
                                    } catch (Exception e) {
                                        // ignore
                                    }
                                }
                                files.add(new FileEntry(
                                        fileName, Files.size(f), Files.getLastModifiedTime(f).toMillis(), code));
                            }
                        }
                    }
                } catch (Exception e) {
                    // ignore
                }
            }
        }

        Response response = new Response(dir, files);
        return JsonRecordSupport.toJsonObject(response);
    }
}
