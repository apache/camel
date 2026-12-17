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
package org.apache.camel.dsl.jbang.core.commands.validate;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * camel validate with --json: one JSON array on stdout with valid, file and errors of each file, as the MCP tool
 * camel_validate_source answers.
 */
class ValidateJsonTest {

    private static final String ROUTE = Path.of("src/test/resources/route.yaml").toString();

    @TempDir
    Path dir;

    private StringPrinter printer;

    @Test
    void validYamlRoute() throws Exception {
        assertThat(run(main().command(new YamlValidateCommand()), "--json", ROUTE)).isZero();

        JsonArray files = stdoutArray();
        assertThat(files).hasSize(1);
        JsonObject file = files.getMap(0);
        assertThat(file).containsEntry("valid", true).containsEntry("file", ROUTE);
        JsonArray errors = file.getCollection("errors");
        assertThat(errors).isEmpty();
    }

    @Test
    void invalidYamlRouteHasItsErrors() throws Exception {
        Path route = dir.resolve("bad.yaml");
        Files.writeString(route, """
                - from:
                    uri: timer:tick
                    steps:
                      - logg: hello
                """);

        assertThat(run(main().command(new YamlValidateCommand()), "--json", route.toString())).isEqualTo(1);

        JsonObject file = stdoutArray().getMap(0);
        assertThat(file).containsEntry("valid", false).containsEntry("file", route.toString());
        JsonArray errors = file.getCollection("errors");
        assertThat(errors).isNotEmpty();
    }

    @Test
    void propertiesWithAWrongKey() throws Exception {
        Path properties = dir.resolve("application.properties");
        Files.writeString(properties, "camel.main.name = demo\ncamel.main.no-such-option = true\n");

        assertThat(run(main().command(new PropertiesValidateCommand()), "--json", properties.toString())).isEqualTo(1);

        JsonObject file = stdoutArray().getMap(0);
        assertThat(file).containsEntry("valid", false);
        JsonArray errors = file.getCollection("errors");
        assertThat(errors).hasSize(1);
    }

    @Test
    void sourceFiles() throws Exception {
        assertThat(run(main().command(new SourceValidateCommand()), "--json", ROUTE)).isZero();

        JsonObject file = stdoutArray().getMap(0);
        assertThat(file).containsEntry("valid", true);
    }

    @Test
    void aDeprecatedComponentIsANoteAndTheFileStaysValid() throws Exception {
        // CAMEL-28275
        Path route = Files.writeString(dir.resolve("route.camel.yaml"), """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: paho:mytopic
                """);
        assertThat(run(main().command(new SourceValidateCommand()), "--json", route.toString())).isZero();
        JsonObject file = stdoutArray().getMap(0);
        assertThat(file).containsEntry("valid", true);
        JsonArray notes = file.getCollection("notes");
        assertThat(notes).containsExactly("Line 5: the paho component is deprecated");

        // and in text, after the success
        assertThat(run(main().command(new SourceValidateCommand()), route.toString())).isZero();
        assertThat(printer.getStdout()).contains("Validation success (files:1)", "Notes (notes:1)",
                "Line 5: the paho component is deprecated");
    }

    @Test
    void aUriInQuotesIsValidatedAsYamlReadsIt() throws Exception {
        // CAMEL-28477: in double quotes \\\\ is one backslash, and a uri in single quotes is checked too
        assertThat(errorsOf("uri: \"file:in?include=.*\\\\.xml\"")).isEmpty();
        assertThat(errorsOf("uri: 'file:in?include=.*\\\\.xml'")).singleElement()
                .asString().startsWith("Line 3: file: include=.*\\\\.xml matches a literal backslash in the file name");
        assertThat(errorsOf("uri: 'file:in?fooBar=1'")).singleElement()
                .asString().startsWith("Line 3: file: Unknown option 'fooBar'");
        // \. is no escape in double quotes: the YAML is invalid, which is what is reported
        assertThat(errorsOf("uri: \"file:in?include=.*\\.xml\"")).isNotEmpty()
                .noneMatch(e -> e.toString().contains("backslash"));
    }

    private JsonArray errorsOf(String uriLine) throws Exception {
        Path route = Files.writeString(dir.resolve("quoted.camel.yaml"), """
                - route:
                    from:
                      %s
                      steps:
                        - to: file:out
                """.formatted(uriLine));
        int exit = run(main().command(new SourceValidateCommand()), "--json", route.toString());
        JsonObject file = stdoutArray().getMap(0);
        JsonArray errors = file.getCollection("errors");
        assertThat(exit).isEqualTo(errors.isEmpty() ? 0 : 1);
        return errors;
    }

    @Test
    void skippedFileIsAWarningOnStderr() throws Exception {
        Path text = dir.resolve("notes.txt");
        Files.writeString(text, "not a route");

        // nothing is left to validate, so file not found (the error document is printed by the error handler)
        CliException e = assertThrows(CliException.class,
                () -> run(main().command(new YamlValidateCommand()), "--json", text.toString()));
        assertThat(e.getExitCode()).isEqualTo(CliExitCode.FILE_NOT_FOUND);
        assertThat(printer.getStderr()).startsWith("WARN: Skipping non-YAML file");
    }

    @Test
    void nothingToValidateIsNotFound() throws Exception {
        Path text = Files.writeString(dir.resolve("notes.txt"), "not a route");

        CliException e
                = assertThrows(CliException.class, () -> run(main().command(new YamlValidateCommand()), text.toString()));
        assertThat(e.getExitCode()).isEqualTo(CliExitCode.FILE_NOT_FOUND);
        assertThat(e.getMessage()).isEqualTo("No YAML files to validate");
        e = assertThrows(CliException.class, () -> run(main().command(new PropertiesValidateCommand()), text.toString()));
        assertThat(e.getMessage()).isEqualTo("No properties files to validate");
    }

    @Test
    void theCommandsAgreeOnMissingFilesAndNothingToDo() throws Exception {
        // validate yaml reported a validation error with exit code 1 for a missing file, validate source said
        // "Validation success (files:0)" and validate normalize exited 0 for nothing to do (CAMEL-26933)
        String missing = dir.resolve("nope.yaml").toString();
        CliException e = assertThrows(CliException.class, () -> run(main().command(new YamlValidateCommand()), missing));
        assertThat(e.getExitCode()).isEqualTo(CliExitCode.FILE_NOT_FOUND);
        assertThat(e.getMessage()).isEqualTo("File not found: " + missing);

        Path text = Files.writeString(dir.resolve("notes.txt"), "not a route");
        e = assertThrows(CliException.class, () -> run(main().command(new SourceValidateCommand()), text.toString()));
        assertThat(e.getExitCode()).isEqualTo(CliExitCode.FILE_NOT_FOUND);
        assertThat(e.getMessage()).startsWith("No files to validate");

        e = assertThrows(CliException.class, () -> run(main().command(new YamlNormalizeCommand()), text.toString()));
        assertThat(e.getExitCode()).isEqualTo(CliExitCode.FILE_NOT_FOUND);
        assertThat(e.getMessage()).isEqualTo("No YAML files to normalize");
    }

    private CamelJBangMain main() {
        printer = new StringPrinter();
        return new CamelJBangMain().withPrinter(printer);
    }

    private static int run(CamelCommand command, String... args) throws Exception {
        CommandLineTestHelper.parse(command, args);
        return command.doCall();
    }

    private JsonArray stdoutArray() {
        JsonArray doc = Jsoner.deserialize(printer.getStdout(), (JsonArray) null);
        assertThat(doc).as("stdout must be one JSON array: " + printer.getStdout()).isNotNull();
        return doc;
    }
}
