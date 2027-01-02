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
package org.apache.camel.dsl.jbang.core.commands.catalog;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.CamelCommandBaseTestSupport;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.commands.MavenResolverMixin;
import org.apache.camel.dsl.jbang.core.commands.ai.CatalogSamples;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class CatalogDocTest extends CamelCommandBaseTestSupport {

    @Test
    public void shouldDocumentAComponentWithoutTheKameletCatalog() throws Exception {
        CatalogDoc command = createCommand("timer", false);
        // a Kamelet catalog that cannot be downloaded: the component is found before it is needed
        command.kameletsVersion = "0.0.0-no-such-version";

        int exit = command.doCall();

        Assertions.assertEquals(0, exit);
        Assertions.assertTrue(printer.getOutput().contains("timer"), "Should document the timer component");
    }

    @Test
    public void shouldPrintTheSamplesOfAComponent() throws Exception {
        CatalogDoc command = createCommand("kafka", true);

        int exit = command.doCall();

        Assertions.assertEquals(0, exit);
        String output = printer.getOutput();
        Assertions.assertTrue(output.startsWith("# Samples of the kafka component\n# Where: an endpoint uri"), output);
        Assertions.assertTrue(output.contains("# Source: kafka-component.adoc"), output);
        Assertions.assertTrue(output.contains("- route:"), output);
        Assertions.assertTrue(output.contains("uri: kafka:"), output);
    }

    @Test
    public void shouldPrintTheSamplesOfAnEip() throws Exception {
        for (String name : new String[] { "split", "eip:split" }) {
            printer = new StringPrinter();
            CatalogDoc command = createCommand(name, true);

            Assertions.assertEquals(0, command.doCall());

            String output = printer.getOutput();
            Assertions.assertTrue(output.startsWith("# Samples of the split EIP\n# Where: a step inside the steps"),
                    output);
            Assertions.assertTrue(output.contains("# Source: split-eip.adoc"), output);
            Assertions.assertTrue(output.contains("- split:"), output);
            // not the documentation of the options
            Assertions.assertFalse(output.contains("The split EIP supports"), output);
        }
    }

    @Test
    public void shouldPrintTheSamplesOfTheEipWithTheNameOfAComponentWithThePrefix() throws Exception {
        CatalogDoc command = createCommand("log", true);
        Assertions.assertEquals(0, command.doCall());
        Assertions.assertTrue(printer.getOutput().startsWith("# Samples of the log component"), printer.getOutput());

        printer = new StringPrinter();
        command = createCommand("eip:log", true);
        Assertions.assertEquals(0, command.doCall());
        Assertions.assertTrue(printer.getOutput().startsWith("# Samples of the log EIP"), printer.getOutput());
        Assertions.assertTrue(printer.getOutput().contains("- log:"), printer.getOutput());
    }

    @Test
    public void shouldPrintTheSamplesOfADataFormatAndALanguage() throws Exception {
        CatalogDoc command = createCommand("csv", true);
        Assertions.assertEquals(0, command.doCall());
        String output = printer.getOutput();
        Assertions.assertTrue(output.startsWith("# Samples of the csv data format"), output);
        Assertions.assertTrue(output.contains("# Source: csv-dataformat.adoc"), output);
        Assertions.assertTrue(output.contains("csv:"), output);

        printer = new StringPrinter();
        command = createCommand("jsonpath", true);
        Assertions.assertEquals(0, command.doCall());
        output = printer.getOutput();
        Assertions.assertTrue(output.startsWith("# Samples of the jsonpath language"), output);
        Assertions.assertTrue(output.contains("jsonpath:"), output);
    }

    @Test
    public void shouldPrintTheSamplesOfATopLevelEntry() throws Exception {
        CatalogDoc command = createCommand("onException", true);
        Assertions.assertEquals(0, command.doCall());
        String output = printer.getOutput();
        Assertions.assertTrue(output.startsWith("# Samples of the onException EIP\n# Where: top-level entry"), output);
        Assertions.assertTrue(output.contains("# Note: the error handler and onException act only"), output);
        Assertions.assertTrue(output.contains("- onException:"), output);

        // an entry of a route file that is not an EIP
        printer = new StringPrinter();
        command = createCommand("beans", true);
        Assertions.assertEquals(0, command.doCall());
        Assertions.assertTrue(printer.getOutput().startsWith("# Samples of the beans entry"), printer.getOutput());
        Assertions.assertTrue(printer.getOutput().contains("- beans:"), printer.getOutput());
    }

    @Test
    public void shouldPrintTheSamplesOfAnotherNameOfAnEip() throws Exception {
        CatalogDoc command = createCommand("eip:dedup", true);

        Assertions.assertEquals(0, command.doCall());

        String output = printer.getOutput();
        Assertions.assertTrue(output.startsWith("# Samples of the idempotentConsumer EIP"), output);
        Assertions.assertTrue(output.contains("# Note: 'dedup' is done with the idempotentConsumer EIP"), output);
        Assertions.assertTrue(output.contains("# Recipe with the complete route: camel catalog recipe --id="), output);
    }

    @Test
    public void shouldPrintTheSamplesAsJson() throws Exception {
        CatalogDoc command = createCommand("jsonpath", true);
        command.jsonOutput = true;

        Assertions.assertEquals(0, command.doCall());

        // the answer of the MCP tool camel_catalog_sample
        JsonObject answer = Jsoner.deserialize(printer.getOutput(), (JsonObject) null);
        Assertions.assertNotNull(answer, printer.getOutput());
        Assertions.assertEquals("jsonpath", answer.getString("name"));
        Assertions.assertEquals("language", answer.getString("kind"));
        Assertions.assertNotNull(answer.getString("placement"));
        JsonArray samples = (JsonArray) answer.get("samples");
        Assertions.assertEquals(CatalogSamples.DEFAULT_LIMIT, samples.size(), printer.getOutput());
        JsonObject sample = (JsonObject) samples.get(0);
        Assertions.assertTrue(sample.getString("source").startsWith("jsonpath-language.adoc"), printer.getOutput());
        Assertions.assertTrue(sample.getString("yaml").contains("jsonpath:"), printer.getOutput());
        Assertions.assertTrue(answer.getInteger("count") >= samples.size(), printer.getOutput());
    }

    @Test
    public void shouldGenerateARouteForAComponentWithoutAnExample() throws Exception {
        CatalogDoc command = createCommandWithoutExamples("timer");
        Assertions.assertEquals(0, command.doCall());
        String output = printer.getOutput();
        Assertions.assertTrue(output.startsWith("# Samples of the timer component"), output);
        Assertions.assertTrue(output.contains("# Source: generated from the endpoint syntax"), output);
        Assertions.assertTrue(output.contains("uri: \"timer:"), output);
        Assertions.assertTrue(output.contains("camel run my-route.yaml"), output);

        printer = new StringPrinter();
        command = createCommandWithoutExamples("timer");
        command.jsonOutput = true;
        Assertions.assertEquals(0, command.doCall());
        JsonObject answer = Jsoner.deserialize(printer.getOutput(), (JsonObject) null);
        Assertions.assertNotNull(answer, printer.getOutput());
        Assertions.assertEquals("component", answer.getString("kind"));
        JsonObject sample = (JsonObject) ((JsonArray) answer.get("samples")).get(0);
        Assertions.assertTrue(sample.getString("source").startsWith("generated from the endpoint syntax"),
                printer.getOutput());
    }

    @Test
    public void shouldGenerateARouteForAConsumerAndAProducer() {
        CatalogDoc command = createCommand("timer", true);
        command.catalog = new DefaultCamelCatalog();

        String route = command.generatedRoute(command.catalog.componentModel("timer"));
        Assertions.assertTrue(route.contains("uri: \"timer:"), route);
        Assertions.assertTrue(route.contains("uri: \"log:timer\""), "a consumer routes to log: " + route);

        route = command.generatedRoute(command.catalog.componentModel("log"));
        Assertions.assertTrue(route.contains("uri: \"timer:tick\""), "a producer gets a timer in front: " + route);
        Assertions.assertTrue(route.contains("uri: \"log:"), route);
    }

    @Test
    public void shouldReportANameWithoutASample() {
        // a language whose documentation has no YAML example
        CatalogDoc command = createCommand("language:file", true);
        CliException e = Assertions.assertThrows(CliException.class, command::doCall);
        Assertions.assertEquals(CliExitCode.NOT_FOUND, e.getExitCode());
        Assertions.assertEquals("No sample for file: the documentation of the file language has no YAML example;"
                                + " camel doc language:file gives its options",
                e.getMessage());
        Assertions.assertEquals("", printer.getOutput());

        // a Kamelet, which --example has no samples of (and not its documentation instead)
        command = createCommand("aws-s3-source", true);
        e = Assertions.assertThrows(CliException.class, command::doCall);
        Assertions.assertEquals(CliExitCode.NOT_FOUND, e.getExitCode());
        Assertions.assertTrue(e.getMessage().startsWith("No sample for aws-s3-source: --example has samples of an EIP"),
                e.getMessage());

        // an unknown name: as without --example
        command = createCommand("eip:spllit", true);
        e = Assertions.assertThrows(CliException.class, command::doCall);
        Assertions.assertEquals(CliExitCode.NOT_FOUND, e.getExitCode());
        Assertions.assertTrue(e.getMessage().startsWith("Camel eip: spllit not found. Did you mean? split"),
                e.getMessage());
        Assertions.assertEquals("", printer.getOutput());
    }

    @Test
    public void shouldPrintStandardDocWithoutExampleFlag() throws Exception {
        CatalogDoc command = createCommand("timer", false);

        int exit = command.doCall();

        Assertions.assertEquals(0, exit);
        String output = printer.getOutput();
        Assertions.assertTrue(output.contains("Component Name: timer"), "Should show standard doc");
        Assertions.assertFalse(output.contains("camel run my-route.yaml"), "Should not show example run hint");
    }

    @Test
    public void shouldReportUnknownComponentAsNotFound() {
        CatalogDoc command = createCommand("component:no-such-component-xyz", false);

        CliException e = Assertions.assertThrows(CliException.class, command::doCall);

        Assertions.assertEquals(CliExitCode.NOT_FOUND, e.getExitCode());
        Assertions.assertTrue(e.getMessage().startsWith("Camel component: no-such-component-xyz not found"),
                e.getMessage());
        Assertions.assertEquals("", printer.getOutput());
    }

    @Test
    public void shouldPrintComponentDocAsJson() throws Exception {
        CatalogDoc command = createCommand("timer", false);
        command.jsonOutput = true;

        int exit = command.doCall();

        Assertions.assertEquals(0, exit);
        JsonObject doc = Jsoner.deserialize(printer.getOutput(), (JsonObject) null);
        Assertions.assertNotNull(doc, printer.getOutput());
        Assertions.assertEquals("component", doc.getString("kind"));
        Assertions.assertEquals("timer", doc.getString("name"));
    }

    @Test
    public void shouldDocumentAnEip() throws Exception {
        CatalogDoc command = createCommand("split", false);

        int exit = command.doCall();

        Assertions.assertEquals(0, exit);
        String output = printer.getOutput();
        Assertions.assertTrue(output.startsWith("EIP Name: split"), output);
        Assertions.assertTrue(output.contains("The split EIP supports (total: "), output);
        Assertions.assertTrue(output.contains("aggregationStrategy"), output);
        Assertions.assertTrue(output.contains("/eips/split-eip.html"), output);
    }

    @Test
    public void shouldDocumentTheEipWithTheNameOfAComponentWithThePrefix() throws Exception {
        CatalogDoc command = createCommand("log", false);
        Assertions.assertEquals(0, command.doCall());
        Assertions.assertTrue(printer.getOutput().startsWith("Component Name: log"), printer.getOutput());

        printer = new StringPrinter();
        command = createCommand("eip:log", false);
        Assertions.assertEquals(0, command.doCall());
        Assertions.assertTrue(printer.getOutput().startsWith("EIP Name: log"), printer.getOutput());
    }

    @Test
    public void shouldPrintTheLinkOfAnEip() throws Exception {
        CatalogDoc command = createCommand("split", false);
        command.url = true;

        Assertions.assertEquals(0, command.doCall());

        String output = printer.getOutput();
        Assertions.assertTrue(output.matches("https://camel\\.apache\\.org/components/[^/]+/eips/split-eip\\.html"),
                output);
    }

    @Test
    public void shouldSuggestASimilarEip() {
        CatalogDoc command = createCommand("eip:spllit", false);

        CliException e = Assertions.assertThrows(CliException.class, command::doCall);

        Assertions.assertEquals(CliExitCode.NOT_FOUND, e.getExitCode());
        Assertions.assertTrue(e.getMessage().startsWith("Camel eip: spllit not found. Did you mean? split"),
                e.getMessage());
    }

    @Test
    public void shouldPrintEipDocAsJson() throws Exception {
        CatalogDoc command = createCommand("split", false);
        command.jsonOutput = true;

        Assertions.assertEquals(0, command.doCall());

        JsonObject doc = Jsoner.deserialize(printer.getOutput(), (JsonObject) null);
        Assertions.assertNotNull(doc, printer.getOutput());
        Assertions.assertEquals("eip", doc.getString("kind"));
    }

    @Test
    public void shouldDocumentADataFormatAndALanguage() throws Exception {
        CatalogDoc command = createCommand("jackson", false);
        Assertions.assertEquals(0, command.doCall());
        Assertions.assertTrue(printer.getOutput().startsWith("Dataformat Name: jackson"), printer.getOutput());
        Assertions.assertTrue(printer.getOutput().contains("<artifactId>camel-jackson3</artifactId>"),
                printer.getOutput());

        printer = new StringPrinter();
        command = createCommand("language:simple", false);
        Assertions.assertEquals(0, command.doCall());
        Assertions.assertTrue(printer.getOutput().startsWith("Language Name: simple"), printer.getOutput());
    }

    @Test
    public void shouldPrintTheFakeWorlds() throws Exception {
        // CAMEL-27257: the fake worlds of camel-test-dst for the consumer of the component
        CatalogDoc command = createCommand("aws2-sqs", false);
        Assertions.assertEquals(0, command.doCall());
        String output = printer.getOutput();
        Assertions.assertTrue(output.contains("Deterministic simulation tests (fake worlds of camel-test-dst"), output);
        Assertions.assertTrue(output.contains("  SqsWorld (tests: SqsRedeliveryDstTest, SqsVisibilityDstTest)"), output);
        Assertions.assertTrue(output.contains("    fake: FakeSqs"), output);
        Assertions.assertTrue(output.contains("      - ReceiveMessage fails"), output);
        Assertions.assertTrue(output.contains("-Ddst.seed=<seed>"), output);

        printer = new StringPrinter();
        command = createCommand("timer", false);
        Assertions.assertEquals(0, command.doCall());
        Assertions.assertFalse(printer.getOutput().contains("Deterministic simulation"), printer.getOutput());

        // the page the output names
        printer = new StringPrinter();
        command = createCommand("test-dst", false);
        Assertions.assertEquals(0, command.doCall(), printer.getOutput());
    }

    @Test
    public void shouldPrintTheMessageBody() throws Exception {
        // CAMEL-24961: the body at each side, as the documentation page shows it
        CatalogDoc command = createCommand("file", false);
        Assertions.assertEquals(0, command.doCall());
        String output = printer.getOutput();
        Assertions.assertTrue(output.contains("Message body (with the default options"), output);
        Assertions.assertTrue(output.contains("Producer input"), output);
        Assertions.assertTrue(output.contains("text, bytes, stream or file"), output);

        printer = new StringPrinter();
        command = createCommand("jackson", false);
        Assertions.assertEquals(0, command.doCall());
        Assertions.assertTrue(printer.getOutput().contains("Unmarshal output"), printer.getOutput());

        // an EIP: the body after it and the body its steps start with (CAMEL-25928)
        printer = new StringPrinter();
        command = createCommand("eip:split", false);
        Assertions.assertEquals(0, command.doCall());
        output = printer.getOutput();
        Assertions.assertTrue(output.contains("Message body (with the default options"), output);
        Assertions.assertTrue(output.contains("EIP output"), output);
        Assertions.assertTrue(output.contains("Steps"), output);
        Assertions.assertTrue(output.contains("Each part of what the expression gives"), output);
        // CAMEL-26931: an EIP has no first version in the catalog, which printed an empty Since line
        Assertions.assertFalse(output.lines().anyMatch(l -> l.strip().equals("Since:")), output);
    }

    @Test
    public void shouldFilterTheOptions() throws Exception {
        CatalogDoc command = createCommand("timer", false);
        command.filter = "delay";

        Assertions.assertEquals(0, command.doCall());

        String output = printer.getOutput();
        Assertions.assertTrue(output.contains("match-filter: "), output);
        Assertions.assertTrue(output.contains("delay"), output);
        Assertions.assertFalse(output.contains("repeatCount"), output);
    }

    @Test
    public void shouldDocumentCamelMain() throws Exception {
        CatalogDoc command = createCommand("main", false);

        Assertions.assertEquals(0, command.doCall());

        Assertions.assertTrue(printer.getOutput().startsWith("Name: main"), printer.getOutput());
    }

    /**
     * The command with a catalog where the page of this component has no example, as a real page can get one at any
     * time.
     */
    private CatalogDoc createCommandWithoutExamples(String component) {
        return createCommand(new CatalogDoc() {
            @Override
            CamelCatalog loadCatalog() {
                return new DefaultCamelCatalog() {
                    @Override
                    public String asciiDoc(String name) {
                        return name.equals(component + "-component")
                                ? "= " + component + "\n\nNo example here.\n" : super.asciiDoc(name);
                    }
                };
            }
        }, component, true);
    }

    private CatalogDoc createCommand(String name, boolean example) {
        return createCommand(new CatalogDoc(), name, example);
    }

    private CatalogDoc createCommand(CatalogDoc doc, String name, boolean example) {
        CatalogDoc command = new CamelJBangMain().withPrinter(printer).command(doc);
        command.name = name;
        command.example = example;
        command.mavenResolver = new MavenResolverMixin();
        return command;
    }
}
