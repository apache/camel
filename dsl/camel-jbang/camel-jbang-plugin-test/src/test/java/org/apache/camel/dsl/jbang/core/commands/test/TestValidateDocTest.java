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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.CommandTree;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * camel test validate and camel test doc: the Citrus test check and the Citrus YAML test DSL for a model that only has
 * a shell (CAMEL-27525).
 */
class TestValidateDocTest {

    private static final String ROUTE = """
            - route:
                id: orders
                from:
                  uri: platform-http:/orders
                  steps:
                    - setBody:
                        constant: '{"status": "accepted"}'
            """;

    private static final String TEST = """
            name: orders
            actions:
              - camel:
                  jbang:
                    run:
                      integration:
                        file: ../orders.camel.yaml
              - http:
                  client: http://localhost:8080
                  sendRequest:
                    POST:
                      path: /orders
                      %s
              - http:
                  client: http://localhost:8080
                  receiveResponse:
                    response:
                      %s: 200
            """;

    @TempDir
    Path dir;

    private StringPrinter printer;
    private Path home;
    private int exitCode;

    @BeforeEach
    void setup() {
        printer = new StringPrinter();
        home = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(dir.resolve("home").toString());
    }

    @AfterEach
    void restore() {
        CommandLineHelper.useHomeDir(home.toString());
    }

    @Test
    void validateNamesTheProblemsOfATest() throws Exception {
        Path test = project("payload: '{\"id\": 1}'", "statusCode");

        run("test", "validate", test.toString());

        String out = printer.getOutput();
        assertEquals(1, exitCode, out);
        assertTrue(out.contains("INVALID " + test.getParent().getParent().relativize(test).toString().replace('\\', '/')),
                out);
        assertTrue(out.contains("Line 13: payload is not a key of http.sendRequest.POST, which takes accept, body"), out);
        assertTrue(out.contains("statusCode is not a key of http.receiveResponse.response"), out);
        // what the MCP tool says to an agent that writes the file is not said on the shell
        assertFalse(out.contains("before writing the file"), out);
    }

    @Test
    void validateSaysAValidTestIsValid() throws Exception {
        Path test = project("body:\n            data: '{\"id\": 1}'", "status");

        run("test", "validate", test.toString());

        String out = printer.getOutput();
        assertEquals(0, exitCode, out);
        assertTrue(out.contains("OK      test/orders.citrus.it.yaml"), out);
        assertTrue(out.contains("The test is valid."), out);
    }

    @Test
    void validateAnswersAsTheMcpToolInJson() throws Exception {
        Path test = project("payload: '{\"id\": 1}'", "statusCode");

        run("test", "validate", test.toString(), "--json");

        JsonArray answers = (JsonArray) Jsoner.deserialize(printer.getOutput());
        assertEquals(1, answers.size());
        JsonObject answer = (JsonObject) answers.get(0);
        assertEquals(Boolean.FALSE, answer.getBoolean("valid"));
        assertEquals("test/orders.citrus.it.yaml", answer.getString("file"));
        assertEquals(2, answer.getCollection("errors").size());
        assertTrue(answer.getString("message").startsWith("2 problem(s) found"), answer.getString("message"));
        assertEquals(1, exitCode);
    }

    @Test
    void validateSkipsARouteFile() throws Exception {
        project("body:\n            data: x", "status");

        run("test", "validate", dir.resolve("orders.camel.yaml").toString());

        String out = printer.getOutput();
        assertTrue(out.contains("not a Citrus test") && out.contains("camel validate source"), out);
        assertTrue(out.contains("No Citrus tests to check"), out);
        assertNotEquals(0, exitCode);
    }

    @Test
    void theTestsOfTheTestDirectoryAndTheirProject() throws Exception {
        Path test = project("body:\n            data: x", "status");
        Files.writeString(dir.resolve("test/a.citrus.it.yaml"), "name: a\n");
        Files.writeString(dir.resolve("test/notes.yaml"), "a: b\n");

        assertEquals(List.of(dir.resolve("test/a.citrus.it.yaml"), test), TestValidate.testsIn(dir.resolve("test")));
        assertEquals(List.of(), TestValidate.testsIn(dir.resolve("none")));
        // a test below the working directory goes by it; else the directory above its test directory
        assertEquals(dir, TestValidate.projectDir(dir, test));
        assertEquals(dir, TestValidate.projectDir(dir.resolve("other"), test));
        assertEquals("Run it with camel test run.", TestValidate
                .message("2 problem(s) found; fix them before writing the file. Run it with camel test run."));
        assertEquals("The test is valid.", TestValidate.message("The test is valid."));
    }

    @Test
    void docGivesTheKeysOfAnActionWithTheHintsOfTheShell() {
        run("test", "doc", "http:sendRequest");

        String out = printer.getOutput();
        assertEquals(0, exitCode, out);
        assertTrue(out.contains("action: http:sendRequest"), out);
        assertTrue(out.contains("sendRequest: # Send a Http request as a client."), out);
        assertTrue(out.contains("--all shows the advanced keys too"), out);
        assertFalse(out.contains("camel_catalog_doc") || out.contains("includeOptions"), out);
    }

    @Test
    void docOfAFunctionByItsName() {
        run("test", "doc", "changeDate");

        String out = printer.getOutput();
        assertTrue(out.contains("call: citrus:changeDate(value, offset, dateFormat)"), out);
        assertTrue(out.contains("- value: The value to evaluate."), out);
    }

    @Test
    void docOfTheDslInJsonPointsToItsPages() throws Exception {
        run("test", "doc", "--json");

        JsonObject answer = (JsonObject) Jsoner.deserialize(printer.getOutput());
        assertEquals("citrus-test", answer.getString("name"));
        assertTrue(answer.getString("actionHint").startsWith("camel test doc <action>"), answer.getString("actionHint"));
        // only an MCP tool lists the example projects with a Citrus test
        assertFalse(answer.containsKey("examplesHint"));
        assertFalse(printer.getOutput().contains("camel_catalog_doc"));
    }

    @Test
    void docOfAnUnknownPageSaysWhatThereIs() {
        run("test", "doc", "nope");

        String out = printer.getOutput();
        assertEquals(1, exitCode, out);
        assertTrue(out.contains("error: Citrus"), out);
        assertTrue(out.contains("camel test doc endpoints lists the endpoint types"), out);
    }

    /** A project with a route and a test of it, with the given key of the request and of the response status. */
    private Path project(String request, String status) throws Exception {
        Files.writeString(dir.resolve("orders.camel.yaml"), ROUTE);
        Path test = dir.resolve("test/orders.citrus.it.yaml");
        Files.createDirectories(test.getParent());
        Files.writeString(test, TEST.formatted(request, status));
        return test;
    }

    private void run(String... args) {
        new CamelJBangMain() {
            @Override
            public void postAddCommands(CommandTree commandLine, String[] arguments) {
                new TestPlugin().customize(commandLine, this);
                super.postAddCommands(commandLine, arguments);
            }

            @Override
            public void quit(int code) {
                exitCode = code;
            }

            @Override
            public Printer getOut() {
                return printer;
            }
        }.execute(args);
    }
}
