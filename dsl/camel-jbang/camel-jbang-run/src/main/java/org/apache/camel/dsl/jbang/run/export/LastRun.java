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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;

import org.apache.camel.dsl.jbang.run.RunSettings;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.dsl.jbang.run.common.RuntimeUtil;
import org.apache.camel.util.AntPathMatcher;
import org.apache.camel.util.StringHelper;

/**
 * The data that camel run left in the work directory: an export without files exports what was last run.
 */
final class LastRun {

    private static final String INCLUDE = "camel.main.routesIncludePattern";
    private static final String EXCLUDE = "camel.main.routesExcludePattern";

    private LastRun() {
    }

    /**
     * Whether the project is exported with the data of the last run. The data that an earlier export left is not
     * reused, as the files, the application properties and the options of this export can be others.
     */
    static boolean isReused(ExportRequest request) throws IOException {
        Path settings = new RunSettings(request.workDir).getFile();
        if (request.mavenResolver.fresh() || !request.files.isEmpty() || !Files.exists(settings)) {
            return false;
        }
        return !"true".equals(load(settings).getProperty(CamelJBangConstants.EXPORT));
    }

    /**
     * The directory that was last run, such as with camel run . or camel run app, when its data is reused, else null.
     */
    static Path directory(ExportRequest request) throws IOException {
        return isReused(request) ? directory(load(new RunSettings(request.workDir).getFile())) : null;
    }

    private static Path directory(Properties settings) {
        String dir = settings.getProperty(CamelJBangConstants.SOURCE_DIR);
        // a run with files has the files as the routes, and not the pattern of the directory
        return dir != null && ("file:" + dir + "/**?optional=true").equals(settings.getProperty(INCLUDE))
                ? Path.of(dir) : null;
    }

    /**
     * The settings of the last run, to export it. The run of a directory has a pattern as its routes, which has no
     * files to copy, so these are other settings that have the files in the directory now (CAMEL-29016). The settings
     * of the run itself are not changed, as the next export can have other files.
     */
    static Path settings(ExportRequest request) throws IOException {
        Path file = new RunSettings(request.workDir).getFile();
        Properties settings = load(file);
        Path dir = directory(settings);
        if (dir == null) {
            return file;
        }
        Path workDir = request.workDir.resolve("last-run");
        PathUtils.deleteDirectory(workDir);
        Files.createDirectories(workDir);
        RunSettings answer = new RunSettings(workDir);
        for (String line : RuntimeUtil.loadPropertiesLines(file)) {
            String key = StringHelper.before(line, "=");
            if (!INCLUDE.equals(key) && !EXCLUDE.equals(key)) {
                answer.write(key, StringHelper.after(line, "="));
            }
        }
        answer.write(INCLUDE, routes(dir, settings.getProperty(EXCLUDE)));
        return answer.getFile();
    }

    /**
     * The routes, Kamelets and Java sources of the directory, without those that the run left out (--exclude).
     */
    private static String routes(Path dir, String excluded) {
        String[] excludes = excluded != null ? excluded.trim().split("\\s*,\\s*") : new String[0];
        List<String> files = ExportHelper.camelSources(dir);
        return files.stream()
                // the location that the run has for the file, which the patterns are for
                .filter(f -> !AntPathMatcher.INSTANCE.anyMatch(excludes, "file:" + dir.toString().replace('\\', '/') + "/" + f))
                .map(f -> "file:" + dir.resolve(f).normalize().toString().replace('\\', '/'))
                .collect(Collectors.joining(","));
    }

    private static Properties load(Path settings) throws IOException {
        Properties answer = new Properties();
        RuntimeUtil.loadProperties(answer, settings);
        return answer;
    }
}
