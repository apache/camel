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

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.CommandTree;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Citrus test examples on the shell: camel test init --example, camel test doc examples and example:<kind>, and the
 * pointer of camel test validate (CAMEL-27523).
 */
class TestExamplesTest {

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
    void initWritesAnExampleAsTheTestFile() throws Exception {
        run("test", "init", "payments.citrus.it.yaml", "--example=sql", "--directory=" + dir.resolve("test"));

        String out = printer.getOutput();
        assertEquals(0, exitCode, out);
        String test = Files.readString(dir.resolve("test/payments.citrus.it.yaml"));
        assertTrue(test.startsWith("name: payments-test\n"), test);
        assertTrue(test.contains("file: \"../orders.camel.yaml\""), test);
        assertTrue(Files.readString(dir.resolve("orders.camel.yaml")).contains("uri: sql"));
        assertTrue(Files.readString(dir.resolve("application.properties")).contains("spring.datasource.url="));
        assertTrue(out.contains("camel test run test/payments.citrus.it.yaml"), out);
        assertTrue(out.contains("Docker"), out);
    }

    @Test
    void initKeepsTheFilesThatExistUnlessForced() throws Exception {
        Files.writeString(dir.resolve("orders.camel.yaml"), "mine");

        run("test", "init", "orders", "--example=http-server", "--directory=" + dir.resolve("test"));

        assertEquals("mine", Files.readString(dir.resolve("orders.camel.yaml")));
        assertTrue(Files.readString(dir.resolve("test/orders.citrus.it.yaml")).contains("sendRequest:"));
        assertTrue(printer.getOutput().contains("orders.camel.yaml, which exists (--force replaces it)"),
                printer.getOutput());

        run("test", "init", "orders", "--example=http-server", "--force", "--directory=" + dir.resolve("test"));
        assertTrue(Files.readString(dir.resolve("orders.camel.yaml")).contains("platform-http"));
    }

    @Test
    void initOfAnUnknownExampleNamesTheExamples() {
        run("test", "init", "orders", "--example=jms", "--directory=" + dir.resolve("test"));

        assertNotEquals(0, exitCode, printer.getOutput());
        assertTrue(printer.getOutput().contains("http-server, log, kafka, sql"), printer.getOutput());
        assertFalse(Files.exists(dir.resolve("test/orders.citrus.it.yaml")));
    }

    @Test
    void docListsTheExamplesAndGivesOne() {
        run("test", "doc", "examples");
        String out = printer.getOutput();
        assertEquals(0, exitCode, out);
        assertTrue(out.contains("- http-server: A route that serves HTTP"), out);
        assertTrue(out.contains("camel test doc example:<kind>"), out);

        printer = new StringPrinter();
        run("test", "doc", "example:sql");
        out = printer.getOutput();
        assertEquals(0, exitCode, out);
        assertTrue(out.contains("Citrus test example: SQL database"), out);
        assertTrue(out.contains("- application.properties"), out);
        assertTrue(out.contains("service: \"postgres\""), out);
        assertTrue(out.contains("camel test doc examples lists the examples"), out);
        assertFalse(out.contains("camel_catalog"), out);
    }

    @Test
    void validatePointsToTheExampleOfTheRoute() throws Exception {
        Files.writeString(dir.resolve("orders.camel.yaml"), """
                - route:
                    from:
                      uri: kafka:orders
                      steps:
                        - log: "${body}"
                """);
        Path test = dir.resolve("test/orders.citrus.it.yaml");
        Files.createDirectories(test.getParent());
        Files.writeString(test, """
                name: orders-test
                actions:
                  - camel:
                      cli:
                        run:
                          integration:
                            file: ../orders.camel.yaml
                  - camel:
                      cli:
                        verify:
                          integration: orders
                          logMesage: hello
                """);

        run("test", "validate", test.toString());

        String out = printer.getOutput();
        assertEquals(1, exitCode, out);
        assertTrue(out.contains("A Citrus test that works for a route of this kind (Kafka), with the route it tests:"
                                + " camel test doc example:kafka."),
                out);
    }

    private void run(String... args) {
        exitCode = 0;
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
