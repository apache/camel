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
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.run.RunFiles;

/**
 * A variable of a Citrus test, such as <tt>${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS}</tt>, in a route or
 * properties file of the integration (CAMEL-28417). Citrus resolves its variables in the test, and in the system
 * properties its run action gives the integration (also those of a properties file it names), never in a file Camel
 * reads: the integration gets the text as is, and fails with an error such as "Invalid url in bootstrap.servers:
 * ${CITRUS_TESTCONTAINERS_REDPANDA_BOOTSTRAP_SERVERS}".
 */
final class CitrusVariableChecks {

    /** The file of the system properties of a run action: systemProperties: file: application.properties. */
    private static final Pattern SYSTEM_PROPERTIES_FILE
            = Pattern.compile("systemProperties:\\s*\\n\\s*file:\\s*[\"']?([^\"'\\n]+?)[\"']?\\s*(?:\\n|$)");

    private CitrusVariableChecks() {
    }

    /**
     * The problems of a route file, each starting with "Line N: ": Camel never resolves a variable of a Citrus test in
     * a route. None for a properties file, which has {@link #notes(String, String, Path)}.
     *
     * @param fileName  the file name, as given to the validation
     * @param content   the content of the file
     * @param directory the project directory, or null
     */
    static List<String> validate(String fileName, String content, Path directory) {
        return isProperties(fileName) ? List.of() : messages(fileName, content);
    }

    /**
     * The notes of a properties file, each starting with "Line N: ". A properties file that a Citrus test of the
     * project gives its run action as the file of its system properties has none: Citrus resolves its variables.
     */
    static List<String> notes(String fileName, String content, Path directory) {
        if (!isProperties(fileName) || content == null || !content.contains("${CITRUS_")
                || passedByATest(fileName, directory)) {
            return List.of();
        }
        return messages(fileName, content);
    }

    private static boolean isProperties(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".properties");
    }

    private static List<String> messages(String fileName, String content) {
        List<RunFiles.CitrusVariable> variables = RunFiles.citrusVariables(fileName, content);
        List<String> answer = new ArrayList<>();
        for (RunFiles.CitrusVariable v : variables) {
            answer.add("Line " + v.line() + ": " + v.message());
        }
        return answer;
    }

    /** Whether a Citrus test of the project names the properties file as the file of the system properties of a run. */
    static boolean passedByATest(String fileName, Path directory) {
        if (directory == null) {
            return false;
        }
        String name;
        try {
            name = Path.of(fileName).getFileName().toString();
        } catch (InvalidPathException e) {
            return false;
        }
        for (Path dir : List.of(directory, directory.resolve("test"))) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> files = Files.list(dir)) {
                for (Path test : files.filter(RunFiles::isCitrusTest).toList()) {
                    Matcher m = SYSTEM_PROPERTIES_FILE.matcher(Files.readString(test));
                    while (m.find()) {
                        String file = m.group(1).strip();
                        if (file.equals(name) || file.endsWith("/" + name)) {
                            return true;
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                // not a test that can be read
            }
        }
        return false;
    }
}
