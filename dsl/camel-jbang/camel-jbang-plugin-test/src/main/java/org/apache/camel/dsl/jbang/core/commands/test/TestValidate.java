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
package org.apache.camel.dsl.jbang.core.commands.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.commands.ai.AuthoringTools;
import org.apache.camel.dsl.jbang.core.commands.ai.SourceValidator;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolContext;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Checks Citrus tests against the test schema and catalog of Citrus, with the answer of the MCP tool
 * camel_validate_source, so a model that only has a shell can check a test before it runs it (CAMEL-27525).
 */
@CommandDefinition(name = "validate",
                   description = "Check Citrus tests against the test schema and catalog of Citrus, before they run",
                   generateHelp = true)
public class TestValidate extends CamelCommand {

    private static final Pattern PROBLEMS = Pattern.compile("\\d+ problem\\(s\\) found; fix them before writing the file\\.?");

    @Arguments(description = "The tests to check (default: the tests in the test directory)", paramLabel = "files")
    List<String> files = new ArrayList<>();

    @Option(name = "json", hasValue = false,
            description = "Output in JSON format: valid, file, errors, notes, fixes and message of each test, as the MCP"
                          + " tool camel_validate_source answers")
    boolean jsonOutput;

    @Override
    public Integer doCall() throws Exception {
        Path cwd = Path.of("").toAbsolutePath();
        List<Path> tests = new ArrayList<>();
        if (files.isEmpty()) {
            tests.addAll(testsIn(cwd.resolve(TestPlugin.TEST_DIR)));
        } else {
            for (String f : files) {
                Path p = cwd.resolve(f).normalize();
                if (!Files.isRegularFile(p)) {
                    throw CliException.fileNotFound("Test file not found: " + f);
                }
                if (!SourceValidator.isCitrusTest(p.getFileName().toString())) {
                    printer().printWarn("Skipping " + f + ": not a Citrus test (test/<name>.citrus.it.yaml);"
                                        + " camel validate source checks routes");
                    continue;
                }
                tests.add(p);
            }
        }
        if (tests.isEmpty()) {
            throw CliException.fileNotFound(
                    "No Citrus tests to check (test/<name>.citrus.it.yaml); camel test init <file> creates one");
        }

        ToolContext ctx = new ToolContext();
        List<JsonObject> answers = new ArrayList<>();
        for (Path test : tests) {
            // the start note looks for the route file from the project directory, which the test names from its own
            Path dir = projectDir(cwd, test);
            String file = dir.relativize(test).toString().replace('\\', '/');
            // the pages of camel_catalog_doc the answer points to are pages of camel test doc
            answers.add(TestDoc.forShell(AuthoringTools.validate(ctx, dir, file, Files.readString(test))));
        }
        boolean valid = answers.stream().allMatch(a -> Boolean.TRUE.equals(a.getBoolean("valid")));
        if (jsonOutput) {
            JsonOutput.printList(printer(), answers);
        } else {
            printer().println(text(answers));
        }
        return valid ? 0 : 1;
    }

    /** The Citrus tests of a directory, by name. */
    static List<Path> testsIn(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(Files::isRegularFile)
                    .filter(p -> SourceValidator.isCitrusTest(p.getFileName().toString()))
                    .sorted()
                    .toList();
        }
    }

    /**
     * The project directory of a test: the working directory when the test is below it, else the directory above the
     * test directory.
     */
    static Path projectDir(Path cwd, Path test) {
        if (test.startsWith(cwd)) {
            return cwd;
        }
        Path parent = test.getParent();
        if (parent != null && TestPlugin.TEST_DIR.equals(String.valueOf(parent.getFileName())) && parent.getParent() != null) {
            return parent.getParent();
        }
        return parent != null ? parent : cwd;
    }

    /** The answers as text: the problems of each test with its message, then the notes and fixes. */
    static String text(List<JsonObject> answers) {
        StringBuilder sb = new StringBuilder();
        for (JsonObject a : answers) {
            boolean valid = Boolean.TRUE.equals(a.getBoolean("valid"));
            sb.append(valid ? "OK      " : "INVALID ").append(a.getString("file")).append('\n');
            appendList(sb, "", a.get("errors"));
            String message = message(a.getString("message"));
            if (!message.isBlank()) {
                for (String line : message.split("\n")) {
                    sb.append("    ").append(line).append('\n');
                }
            }
            if (a.get("notes") instanceof JsonArray notes && !notes.isEmpty()) {
                sb.append("    Notes:\n");
                appendList(sb, "  ", notes);
            }
            if (a.get("fixes") instanceof JsonArray fixes && !fixes.isEmpty()) {
                sb.append("    Fixes:\n");
                for (Object o : fixes) {
                    if (o instanceof JsonObject fix) {
                        sb.append("      Line ").append(fix.get("line")).append(": ").append(fix.getString("fix"))
                                .append('\n');
                    }
                }
            }
            sb.append('\n');
        }
        return sb.toString().stripTrailing();
    }

    /**
     * The message of the answer without what camel_validate_source says to an agent that writes the file: the problems
     * are listed above it, and only a note of the test is left (such as one that the test does not start the route).
     */
    static String message(String message) {
        if (message == null) {
            return "";
        }
        Matcher m = PROBLEMS.matcher(message);
        return m.lookingAt() ? message.substring(m.end()).strip() : message.strip();
    }

    private static void appendList(StringBuilder sb, String indent, Object list) {
        if (list instanceof JsonArray array) {
            for (Object o : array) {
                sb.append("    ").append(indent).append(o).append('\n');
            }
        }
    }
}
