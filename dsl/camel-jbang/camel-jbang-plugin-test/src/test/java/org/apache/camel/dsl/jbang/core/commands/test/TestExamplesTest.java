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

    /** A recording of one request, as camel trace --save --with-reply writes it. */
    private String recording() throws Exception {
        Path folder = Files.createDirectories(dir.resolve("recordings/orders"));
        Files.writeString(dir.resolve("shop.camel.yaml"), "- from:\n    uri: platform-http:/orders\n");
        Files.writeString(folder.resolve("001.txt"), "");
        Files.writeString(folder.resolve("001.request.properties"), "method=GET\npath=/orders\nquery=item\\=MUG\n");
        Files.writeString(folder.resolve("001.reply.json"), "{\"id\": 1, \"createdAt\": \"11:09\"}");
        Files.writeString(folder.resolve("001.calls.json"), "[ { \"endpoint\": \"http://stock/MUG\" } ]");
        return folder.toString();
    }

    @Test
    void initWritesATestOfARecording() throws Exception {
        String[] init = {
                "test", "init", "orders", "--recording=" + recording(), "--ignore=/createdAt",
                "--directory=" + dir.resolve("test") };
        run(init);

        String out = printer.getOutput();
        assertEquals(0, exitCode, out);
        assertTrue(out.contains("test/orders.citrus.it.yaml, which sends 1 recorded request\n"), out);
        assertTrue(out.contains("check it before you commit it"), out);
        assertTrue(out.contains("camel test run test/orders.citrus.it.yaml"), out);
        Path test = dir.resolve("test/orders.citrus.it.yaml");
        String text = Files.readString(test);
        assertTrue(text.contains("file: \"../shop.camel.yaml\""), text);
        assertTrue(text.contains("- \"--stub-answers=test/orders\""), text);
        assertTrue(text.contains("path: \"/orders?item=MUG\""), text);
        assertTrue(text.contains("\"createdAt\":\"@ignore@\""), text);
        assertTrue(Files.exists(dir.resolve("test/orders/001.calls.json")));
        assertTrue(Files.exists(dir.resolve("test/citrus-application.properties")));

        // the test of the user is kept
        Files.writeString(test, "mine");
        Files.writeString(dir.resolve("test/orders/002.calls.json"), "[]");
        Files.writeString(dir.resolve("test/orders/notes.txt"), "mine");
        run(init);
        assertEquals(1, exitCode, printer.getOutput());
        assertTrue(printer.getOutput().contains("orders.citrus.it.yaml exists (--force replaces it)"), printer.getOutput());
        assertEquals("mine", Files.readString(test));

        init[4] = "--force";
        run(init);
        assertEquals(0, exitCode, printer.getOutput());
        assertEquals(text.replace("@ignore@", "11:09").replace("{\"id\":1,\"createdAt\":", "{\"id\": 1, \"createdAt\": "),
                Files.readString(test));
        // the answers of the test before are gone, and other files are kept
        assertFalse(Files.exists(dir.resolve("test/orders/002.calls.json")));
        assertTrue(Files.exists(dir.resolve("test/orders/notes.txt")));
    }

    @Test
    void initOfARecordingThatCannotBeATest() throws Exception {
        run("test", "init", "orders", "--recording=" + dir.resolve("none"), "--directory=" + dir.resolve("test"));
        assertEquals(2, exitCode, printer.getOutput());
        assertTrue(printer.getOutput().contains("does not exist"), printer.getOutput());

        run("test", "init", "orders", "--recording=" + recording(), "--ignore=createdAt",
                "--directory=" + dir.resolve("test"));
        assertEquals(2, exitCode, printer.getOutput());
        assertTrue(printer.getOutput().contains("--ignore takes the path of a value"), printer.getOutput());

        run("test", "init", "orders", "--ignore=/createdAt", "--directory=" + dir.resolve("test"));
        assertEquals(2, exitCode, printer.getOutput());
        assertTrue(printer.getOutput().contains("--ignore needs --recording"), printer.getOutput());

        run("test", "init", "orders", "--recording=" + recording(), "--example=sql", "--directory=" + dir.resolve("test"));
        assertEquals(2, exitCode, printer.getOutput());
        assertTrue(printer.getOutput().contains("--example or --recording, not both"), printer.getOutput());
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
