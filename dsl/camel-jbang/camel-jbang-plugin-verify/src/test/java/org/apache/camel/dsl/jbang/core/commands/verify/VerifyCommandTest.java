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
package org.apache.camel.dsl.jbang.core.commands.verify;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.dsl.jbang.verify.AggregatorModel;
import org.apache.camel.dsl.jbang.verify.BeanReader;
import org.apache.camel.dsl.jbang.verify.Bounds;
import org.apache.camel.dsl.jbang.verify.DirectCallModel;
import org.apache.camel.dsl.jbang.verify.DirectConsumerModel;
import org.apache.camel.dsl.jbang.verify.ExternalConsumerModel;
import org.apache.camel.dsl.jbang.verify.FileConsumerModel;
import org.apache.camel.dsl.jbang.verify.FilterModel;
import org.apache.camel.dsl.jbang.verify.IdempotentConsumerModel;
import org.apache.camel.dsl.jbang.verify.LocalStep;
import org.apache.camel.dsl.jbang.verify.Property;
import org.apache.camel.dsl.jbang.verify.RegistryBeans;
import org.apache.camel.dsl.jbang.verify.RemoteSend;
import org.apache.camel.dsl.jbang.verify.Repository;
import org.apache.camel.dsl.jbang.verify.RepositoryClasses;
import org.apache.camel.dsl.jbang.verify.Result;
import org.apache.camel.dsl.jbang.verify.Result.Verdict;
import org.apache.camel.dsl.jbang.verify.SedaConsumerModel;
import org.apache.camel.dsl.jbang.verify.SedaProducerModel;
import org.apache.camel.dsl.jbang.verify.SplitModel;
import org.apache.camel.dsl.jbang.verify.TextReport;
import org.apache.camel.dsl.jbang.verify.Verifier;
import org.apache.camel.dsl.jbang.verify.VerifyIntegration;
import org.apache.camel.dsl.jbang.verify.VerifyMessage;
import org.apache.camel.dsl.jbang.verify.VerifyRoute;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The acceptance routes of phase 1 of {@code design/verify.adoc}, E1, E2, E4 (in the XML DSL) and E7, read from their
 * route files by {@code camel verify}: the report is the one of the same routes built by hand, as the tests of the
 * verify module build them (without the labels those give the remote sends), with the same verdicts and states.
 */
class VerifyCommandTest {

    private static final String DIR = "src/test/resources/verify/";

    private StringPrinter printer;

    private int verify(String... args) throws Exception {
        printer = new StringPrinter();
        VerifyCommand cmd = new CamelJBangMain().withPrinter(printer).command(new VerifyCommand());
        CommandLineTestHelper.parse(cmd, args);
        return cmd.doCall();
    }

    private static Result check(VerifyIntegration routes, Bounds bounds) {
        return Verifier.check(routes, bounds);
    }

    private static JsonArray array(Object json, String key) {
        return (JsonArray) ((JsonObject) json).get(key);
    }

    private static String source(String file) throws Exception {
        return Files.readString(Path.of(DIR + file));
    }

    @Test
    void readsE1AsTheDesignHasIt() throws Exception {
        VerifyRoute e1 = VerifyRoute.of(
                new FileConsumerModel("target/input-files"),
                LocalStep.log(),
                new IdempotentConsumerModel(
                        "${body}",
                        RepositoryClasses.repository("jpaIdempotentRepository",
                                BeanReader.readJava(source("JpaIdempotentRoute.java"))),
                        LocalStep.log(),
                        new RemoteSend("http:costly-api-call")));
        Bounds bounds = Bounds.of(new VerifyMessage("f1", "A"), new VerifyMessage("f2", "A"), new VerifyMessage("f3", "B"));

        // the default bounds of the command are those of the design: three files, two with the same body
        assertThat(verify(DIR + "JpaIdempotentRoute.java")).isEqualTo(1);
        assertThat(printer.getOutput().strip()).isEqualTo(TextReport.render(e1, bounds).strip());
        assertThat(printer.getOutput())
                .contains("Guarantee: at most once. A file can be moved to .camel before http:costly-api-call gets its"
                          + " body.")
                .contains("4. The JVM crashes before the call to http:costly-api-call. f3 stays in the inbox.");
        Result result = check(VerifyIntegration.of(e1), bounds);
        assertThat(result.states()).isEqualTo(808);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
    }

    @Test
    void readsE2WithItsSplitDirectAndSedaRoutes() throws Exception {
        AggregatorModel aggregator = new AggregatorModel(
                "${body.genre}", LocalStep.log(),
                new SedaProducerModel("processed")).option("completionInterval", "5000");
        VerifyIntegration e2 = VerifyIntegration.of(
                VerifyRoute.of(
                        new FileConsumerModel("{{csv.location}}").option("delay", "1000"),
                        LocalStep.log(),
                        new LocalStep("unmarshal(bindyCsv)"),
                        new SplitModel("${body}", new DirectCallModel("aggregateBooks"))),
                VerifyRoute.of(new DirectConsumerModel("aggregateBooks"), LocalStep.setHeader("BookGenre"), aggregator,
                        // new BookStrategy() of the route, a class of the project
                        LocalStep.assumption("BookStrategy: its constructor or static methods may run while the routes"
                                             + " are built, and are taken, with the objects they return, as changing no system property or other"
                                             + " static state that the routes read")),
                VerifyRoute.of(
                        new SedaConsumerModel("processed"),
                        new LocalStep("marshal(bindyCsv)"),
                        LocalStep.setHeader("CamelFileName"),
                        new RemoteSend("sftp://{{ftp.username}}@{{ftp.host}}:{{ftp.port}}/uploads/books"),
                        LocalStep.log()));
        Bounds bounds = Bounds.of(new VerifyMessage("f1", "A").withParts(2)).withCrashes(0).withStops(1)
                .withFailedCalls(0);

        assertThat(verify(DIR + "BookRoute.java", "--bodies=A", "--records=2", "--crashes=0", "--stops=1",
                "--failed-calls=0")).isEqualTo(1);
        assertThat(printer.getOutput().strip()).isEqualTo(TextReport.render(e2, bounds).strip());
        Result result = check(e2, bounds);
        assertThat(result.states()).isEqualTo(232);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.verdict(Property.GROUP_COMPLETES)).isEqualTo(Verdict.FAILED);
    }

    @Test
    void readsE4FromTheXmlDsl() throws Exception {
        VerifyIntegration e4 = VerifyIntegration.of(VerifyRoute.of(
                new ExternalConsumerModel(
                        "stream:in?promptMessage=Enter a number to be added (STOP to end):&promptDelay=1000"),
                // a bean of a class that verify cannot read, which the aggregator names
                LocalStep.assumption("aggregate.xml: bean myAggregationStrategy, from its bean element, is of a class"
                                     + " that verify cannot read (NumberAggregationStrategy), and is taken to act on"
                                     + " messages only at the steps that name it, not on every route, as an"
                                     + " InterceptStrategy or an EventNotifier would, and to leave the CamelContext"
                                     + " alone"),
                new AggregatorModel(
                        "constant(true)",
                        new LocalStep("transform(The result is: ${body})"),
                        new RemoteSend("stream:out"))
                        .option("completionPredicate", "${body} contains 'STOP'")
                        .option("eagerCheckCompletion", "true")
                        .repository(Repository.memory("myRepo"))));
        Bounds bounds = Bounds.of(new VerifyMessage("m1", "1"), new VerifyMessage("m2", "2"),
                new VerifyMessage("m3", "STOP")).withCrashes(0).withStops(1).withFailedCalls(0);

        assertThat(verify(DIR + "aggregate.xml", "--bodies=1,2,STOP", "--crashes=0", "--stops=1", "--failed-calls=0"))
                .isEqualTo(1);
        assertThat(printer.getOutput().strip()).isEqualTo(TextReport.render(e4, bounds).strip());
        // the class of the bean of the XML DSL says that a crash or a stop empties the repository
        assertThat(printer.getOutput()).doesNotContain("myRepo is persistent");
        Result result = check(e4, bounds);
        assertThat(result.states()).isEqualTo(61);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.verdict(Property.GROUP_COMPLETES)).isEqualTo(Verdict.FAILED);
    }

    @Test
    void readsE7WithTheTimeoutOfItsNestedSendFromAProperty() throws Exception {
        Bounds bounds = Bounds.of(new VerifyMessage("r1", "1")).withCrashes(0).withFailedCalls(0);
        for (String timeout : List.of("0", "30000")) {
            VerifyIntegration e7 = VerifyIntegration.of(
                    VerifyRoute.of(new ExternalConsumerModel("mina:tcp://localhost:9876?sync=true").inOut(),
                            new SedaProducerModel("input")),
                    VerifyRoute.of(new SedaConsumerModel("input"),
                            FilterModel.headerAbsent("nested", LocalStep.setHeader("nested"),
                                    new SedaProducerModel("input").option("timeout", timeout)),
                            LocalStep.bean("bean:processInput"),
                            LocalStep.bean("bean:createResponse")));

            int code = verify(DIR + "RequestReplyRoute.java", "--bodies=1", "--crashes=0", "--failed-calls=0",
                    "--prop=nested.timeout=" + timeout);
            assertThat(printer.getOutput().strip()).isEqualTo(TextReport.render(e7, bounds).strip());
            Result result = check(e7, bounds);
            assertThat(result.states()).isEqualTo(9);
            Verdict deadlock = "0".equals(timeout) ? Verdict.FAILED : Verdict.OK;
            assertThat(result.verdict(Property.NO_DEADLOCK)).isEqualTo(deadlock);
            assertThat(code).isEqualTo("0".equals(timeout) ? 1 : 0);
        }
        assertThat(printer.getOutput()).contains("How NoDeadlock holds by the timeouts:");
    }

    @Test
    void aPlaceholderThatDoesNotResolveIsNotCheckedAndFailsOnlyWithStrict() throws Exception {
        assertThat(verify(DIR + "RequestReplyRoute.java", "--bodies=1", "--crashes=0", "--failed-calls=0"))
                .isZero();
        assertThat(printer.getOutput())
                .contains("Limits   seda:input?timeout={{nested.timeout}}: timeout={{nested.timeout}}: not a duration")
                .contains("NoDeadlock          n/a      not checked");
        assertThat(verify(DIR + "RequestReplyRoute.java", "--bodies=1", "--crashes=0", "--failed-calls=0",
                "--strict")).isEqualTo(1);
    }

    @Test
    void readsThePlaceholdersFromApplicationPropertiesNextToTheFiles(@TempDir Path dir) throws Exception {
        Files.copy(Path.of(DIR + "RequestReplyRoute.java"), dir.resolve("RequestReplyRoute.java"));
        Files.writeString(dir.resolve("application.properties"), "nested.timeout=0\n");

        // a directory is read with the files in it
        assertThat(verify(dir.toString(), "--bodies=1", "--crashes=0", "--failed-calls=0")).isEqualTo(1);
        assertThat(printer.getOutput()).contains("seda:input?timeout=0 ->").contains("NoDeadlock          FAILED");
        // --prop wins
        assertThat(verify(dir.toString(), "--bodies=1", "--crashes=0", "--failed-calls=0",
                "--prop=nested.timeout=30000")).isZero();
    }

    @Test
    void checksOnlyThePropertiesAsked() throws Exception {
        assertThat(verify(DIR + "JpaIdempotentRoute.java", "--check=NoDuplicateEffect")).isZero();
        assertThat(printer.getOutput()).contains("NoDuplicateEffect   ok").doesNotContain("NoLoss    ")
                .doesNotContain("How it happens");
        assertThatThrownBy(() -> verify(DIR + "JpaIdempotentRoute.java", "--check=NoMistake"))
                .isInstanceOf(CliException.class).hasMessageContaining("Unknown property: NoMistake");
    }

    @Test
    void printsJson() throws Exception {
        assertThat(verify(DIR + "JpaIdempotentRoute.java", "--json")).isEqualTo(1);
        JsonObject out = (JsonObject) Jsoner.deserialize(printer.getOutput());
        JsonArray reports = array(out, "reports");
        assertThat(reports).hasSize(1);
        JsonObject report = (JsonObject) reports.get(0);
        assertThat(report.getString("input")).isEqualTo("JpaIdempotentRoute.java: file:target/input-files");
        assertThat(array(report, "routes")).containsExactly(
                "file:target/input-files -> log -> idempotentConsumer(${body}) -> log -> http:costly-api-call");
        assertThat(report.getInteger("states")).isEqualTo(808);
        assertThat(report.getString("guarantee")).isEqualTo("at most once");
        JsonObject bounds = report.getMap("bounds");
        assertThat(bounds.getString("text")).isEqualTo("3 files (2 with the same body), at most 1 crash, at most 1"
                                                       + " failed call");
        assertThat(bounds.getInteger("crashes")).isEqualTo(1);
        JsonArray properties = array(report, "properties");
        JsonObject noLoss = (JsonObject) properties.get(0);
        assertThat(noLoss.getString("property")).isEqualTo("NoLoss");
        assertThat(noLoss.getString("verdict")).isEqualTo("FAILED");
        // a step on one line, however long
        assertThat(array(noLoss, "steps")).hasSize(7).contains(
                "2. f2 (body A) is read. Key A is stored already, by f1, whose call happened: f2 is skipped as a"
                                                               + " duplicate (an intended drop) and moved to .camel.",
                "http:costly-api-call never got B, and no step meant to drop it. No error was logged.");
        JsonArray settings = array(report, "otherSettings");
        assertThat(settings).hasSize(2);
        assertThat(((JsonObject) settings.get(0)).getString("setting")).isEqualTo("eager=false");
        assertThat(array(out, "notChecked")).isEmpty();
    }

    @Test
    void checksEachRouteThatReadsMessagesWithTheRoutesItReaches(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("Routes.java"), """
                import org.apache.camel.builder.RouteBuilder;

                public class Routes extends RouteBuilder {
                    @Override
                    public void configure() {
                        from("file:a").to("seda:shared");
                        from("file:b").to("http:b");
                        from("seda:shared").to("http:a");
                        from("seda:orphan").to("http:c");
                    }
                }
                """);

        assertThat(verify(dir.resolve("Routes.java").toString(), "--json")).isEqualTo(1);
        JsonObject out = (JsonObject) Jsoner.deserialize(printer.getOutput());
        JsonArray reports = array(out, "reports");
        assertThat(reports).hasSize(2);
        assertThat(array(reports.get(0), "routes"))
                .containsExactly("file:a -> seda:shared", "seda:shared -> http:a");
        assertThat(array(reports.get(1), "routes")).containsExactly("file:b -> http:b");
        assertThat(array(out, "notChecked")).containsExactly(
                "Routes.java: the route of seda:orphan: no route that reads messages from outside sends to it");
        // a route that is not checked fails the check only with --strict
        assertThat(verify(dir.resolve("Routes.java").toString(), "--check=GroupCompletes")).isZero();
        assertThat(printer.getOutput()).contains("Not checked:");
        assertThat(verify(dir.resolve("Routes.java").toString(), "--check=GroupCompletes", "--strict")).isEqualTo(1);
    }

    @Test
    void printsTheUriOfAConsumerAsCamelLogsIt(@TempDir Path dir) throws Exception {
        Path routes = dir.resolve("Routes.java");
        Files.writeString(routes, """
                import org.apache.camel.builder.RouteBuilder;

                public class Routes extends RouteBuilder {
                    @Override
                    public void configure() {
                        from("sftp://scott@host/in?password=tiger&delay=5000").to("http:b?apiKey=abc");
                    }
                }
                """);

        verify(routes.toString());
        assertThat(printer.getOutput())
                .contains("Route    sftp://scott@host/in?password=xxxxxx&delay=5000 -> http:b")
                .doesNotContain("tiger").doesNotContain("abc");
    }

    @Test
    void failsWhenThereIsNoRouteFile(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("notes.txt"), "no routes");

        assertThatThrownBy(() -> verify(dir.toString())).isInstanceOf(CliException.class)
                .hasMessageContaining("No Java or XML DSL route files");
        assertThatThrownBy(() -> verify(dir.resolve("missing.java").toString())).isInstanceOf(CliException.class)
                .hasMessageContaining("File not found");
    }

    @Test
    void readsTheSendOfARouteAndItsExchangePattern(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("application.properties"), """
                camel.component.seda.queueSize=2
                camel.component.seda.defaultBlockWhenFull=true
                """);
        Path routes = dir.resolve("Routes.java");
        Files.writeString(routes, """
                import org.apache.camel.ExchangePattern;
                import org.apache.camel.builder.RouteBuilder;

                public class Routes extends RouteBuilder {
                    @Override
                    public void configure() {
                        from("platform-http:/orders")
                            .to(ExchangePattern.InOnly, "seda:a")
                            .to(ExchangePattern.InOnly, "seda:b?exchangePattern=InOut&size=5")
                            .to("seda:c?queueFactory=#priority");
                        from("seda:a").to("http:a");
                        from("seda:b?size=5").to("http:b");
                        from("seda:c").choice().when(simple("${body} == 'x'")).to("http:c").end();
                    }
                }
                """);

        verify(routes.toString(), "--json");
        JsonObject report = (JsonObject) array(Jsoner.deserialize(printer.getOutput()), "reports").get(0);
        assertThat(array(report, "routes")).containsExactly(
                "platform-http:/orders -> seda:a?size=2&blockWhenFull=true (InOnly) ->"
                                                            + " seda:b?size=5&blockWhenFull=true (InOut) ->"
                                                            + " seda:c?queueFactory=#priority&size=2&blockWhenFull=true",
                "seda:a?size=2 -> http:a", "seda:b?size=5 -> http:b", "seda:c?size=2 -> choice");
        assertThat(array(report, "limits")).anySatisfy(l -> assertThat((String) l).contains(
                "queueFactory=#priority: a queue the endpoint does not make itself"))
                .anySatisfy(l -> assertThat((String) l).isEqualTo("choice: no model of verify covers it yet"));
        assertThat(report.getString("guarantee")).isEqualTo("not checked");
    }

    @Test
    void namesTheMessagesByTheirInput() throws Exception {
        VerifyCommand command = new VerifyCommand();
        command.messages = 4;
        assertThat(command.bounds("m").messages()).extracting(VerifyMessage::name, VerifyMessage::body)
                .map(t -> t.toList().toString()).containsExactly("[m1, A]", "[m2, A]", "[m3, B]", "[m4, C]");
    }

    @Test
    void linksAreFollowedAndWhatTheyCannotReachIsALimit(@TempDir Path dir) throws Exception {
        Path elsewhere = Files.createDirectories(dir.resolve("elsewhere"));
        route(elsewhere, "from(\"file:linked\").to(\"http:api\");");
        Path shared = Files.createDirectories(dir.resolve("shared"));
        route(shared, "from(\"file:shared\").to(\"http:api\");");
        Path other = Files.createDirectories(dir.resolve("other"));
        route(other, "from(\"file:other\").to(\"http:api\");");
        Path app = Files.createDirectories(dir.resolve("app"));
        // a link to a file is read as the file, a link to a directory as the directory, and a file reached by two
        // paths once
        assumeTrue(link(app.resolve("R.java"), Path.of("../elsewhere/R.java")), "symbolic links cannot be created");
        link(app.resolve("Again.java"), Path.of("../elsewhere/R.java"));
        link(app.resolve("more"), Path.of("../shared"));

        assertThat(verify(app.toString())).isEqualTo(1);
        String output = printer.getOutput();
        assertThat(output).contains("file:shared ->").doesNotContain("Limits");
        assertThat(output.split("Route    file:linked ->", -1)).hasSize(2);
        // a link and its target given as two files: read once
        assertThat(verify(app.resolve("R.java").toString(), elsewhere.resolve("R.java").toString())).isEqualTo(1);
        assertThat(printer.getOutput().split("Route    file:linked ->", -1)).hasSize(2);

        // a loop of links and a link to nothing are not read, which is a limit, not silent
        // a link to a directory that holds the one given (up -> ..) is a loop too, and does not walk the projects next to
        // it, while a link to one next to it (more -> ../shared) is followed
        link(app.resolve("loop"), Path.of("."));
        link(app.resolve("up"), Path.of(".."));
        link(app.resolve("Gone.java"), Path.of("Missing.java"));
        link(app.resolve("README.md"), Path.of("MISSING.md"));
        assertThat(verify(app.toString())).isZero();
        assertThat(printer.getOutput())
                .contains("loop: a link to a directory that holds it (a loop), which verify does not follow")
                .contains("up: a link to a directory that holds it (a loop), which verify does not follow")
                .contains("file:shared ->").doesNotContain("file:other")
                .contains("Gone.java: a link to a file or directory that does not exist, which verify does not read")
                .doesNotContain("README.md");

        // a route file without read access is a limit too, as a directory without it is
        Files.delete(app.resolve("loop"));
        Files.delete(app.resolve("up"));
        Files.delete(app.resolve("Gone.java"));
        Path locked = Files.createDirectories(app.resolve("locked"));
        Path file = locked.resolve("L.java");
        Files.writeString(file, Files.readString(shared.resolve("R.java")).replace("class R", "class L"));
        assumeTrue(file.toFile().setReadable(false, false) && !Files.isReadable(file),
                "read access cannot be taken away (another file system, or run as root)");
        try {
            assertThat(verify(app.toString())).isZero();
            assertThat(printer.getOutput()).contains("locked/L.java: a file or directory that cannot be read");
        } finally {
            file.toFile().setReadable(true, false);
        }

        // a link to a directory without read access is a limit, as the directory is
        Files.delete(file);
        Files.delete(locked);
        Path closed = Files.createDirectories(dir.resolve("closed"));
        route(closed, "from(\"file:closed\").to(\"http:api\");");
        link(app.resolve("shut"), Path.of("../closed"));
        assumeTrue(closed.toFile().setReadable(false, false) && !Files.isReadable(closed),
                "read access cannot be taken away (another file system, or run as root)");
        try {
            assertThat(verify(app.toString())).isZero();
            assertThat(printer.getOutput()).contains("shut: a file or directory that cannot be read")
                    .doesNotContain("file:closed");
        } finally {
            closed.toFile().setReadable(true, false);
        }
    }

    @Test
    void propertiesAreReadInLatin1AndARouteFileThatIsNotUtf8IsNotRead(@TempDir Path dir) throws Exception {
        // application.properties in ISO-8859-1, as Camel Main and Spring Boot read it: caf\u00e9 is one byte, not UTF-8
        Files.writeString(dir.resolve("application.properties"), "in=caf\u00e9\n", StandardCharsets.ISO_8859_1);
        String routes = route(dir, "from(\"file:{{in}}\").to(\"http:api\");");
        assertThat(verify(routes)).isEqualTo(1);
        assertThat(printer.getOutput()).contains("Route    file:caf\u00e9 -> http:api").doesNotContain("Limits");
        // and in UTF-8 still in ISO-8859-1, as camel run reads it: the two bytes of \u00e9 are two characters
        Files.writeString(dir.resolve("application.properties"), "in=caf\u00e9\n", StandardCharsets.UTF_8);
        assertThat(verify(routes)).isEqualTo(1);
        assertThat(printer.getOutput()).contains("Route    file:caf\u00c3\u00a9 -> http:api").doesNotContain("Limits");

        // a route file that is not UTF-8: a limit when found in a directory, a failure when given by name
        Path other = dir.resolve("Other.java");
        Files.writeString(other, "// caf\u00e9\npublic class Other {\n}\n", StandardCharsets.ISO_8859_1);
        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput()).contains("Other.java: a file that is not UTF-8, which verify does not read");
        assertThatThrownBy(() -> verify(other.toString())).isInstanceOf(CliException.class)
                .hasMessageContaining("Cannot read Other.java: a file that is not UTF-8");
    }

    @Test
    void propertiesAreReadInTheEncodingOfThePropertiesComponent(@TempDir Path dir) throws Exception {
        // camel run sets camel.component.properties.encoding on the properties component, which then reads its
        // properties files again in it: the two bytes of \u00e9 in UTF-8 are one character
        Path app = dir.resolve("application.properties");
        Files.writeString(app, "camel.component.properties.encoding=UTF-8\nin=caf\u00e9\n", StandardCharsets.UTF_8);
        String routes = route(dir, "from(\"file:{{in}}\").to(\"http:api\");");
        assertThat(verify(routes)).isEqualTo(1);
        assertThat(printer.getOutput()).contains("Route    file:caf\u00e9 -> http:api").doesNotContain("Limits");

        // without it, the same file is read in ISO-8859-1
        Files.writeString(app, "in=caf\u00e9\n", StandardCharsets.UTF_8);
        assertThat(verify(routes)).isEqualTo(1);
        assertThat(printer.getOutput()).contains("Route    file:caf\u00c3\u00a9 -> http:api");

        // set in a file of --properties, or by --prop, it applies to every properties file
        Path conf = Files.writeString(dir.resolve("encoding.properties"), "camel.component.properties.encoding=UTF-8\n");
        assertThat(verify(routes, "--properties=" + conf)).isEqualTo(1);
        assertThat(printer.getOutput()).contains("Route    file:caf\u00e9 -> http:api").doesNotContain("Limits");
        assertThat(verify(routes, "--prop=camel.component.properties.encoding=UTF-8")).isEqualTo(1);
        assertThat(printer.getOutput()).contains("Route    file:caf\u00e9 -> http:api").doesNotContain("Limits");

        // a byte that is not UTF-8 is read as the replacement character, as the runtime decodes it, and does not fail
        Files.writeString(app, "camel.component.properties.encoding=UTF-8\nin=caf\u00e9\n", StandardCharsets.ISO_8859_1);
        assertThat(verify(routes)).isEqualTo(1);
        assertThat(printer.getOutput()).contains("Route    file:caf\ufffd -> http:api");
    }

    @Test
    void anUnknownOrEmptyEncodingOfThePropertiesComponentFails(@TempDir Path dir) throws Exception {
        // camel run does not start with it: the properties component cannot read its properties files
        Path app = dir.resolve("application.properties");
        String routes = route(dir, "from(\"file:{{in}}\").to(\"http:api\");");
        Files.writeString(app, "camel.component.properties.encoding=NOPE-1\nin=cafe\n");
        assertThatThrownBy(() -> verify(routes)).isInstanceOf(CliException.class)
                .hasMessageContaining("camel.component.properties.encoding=NOPE-1 is not a charset of this JVM");
        Files.writeString(app, "camel.component.properties.encoding=\nin=cafe\n");
        assertThatThrownBy(() -> verify(routes)).isInstanceOf(CliException.class)
                .hasMessageContaining("camel.component.properties.encoding is empty");

        // camel run gives the value of --prop as it is, and a charset name with a blank is not one; in a file the
        // runtime trims the trailing blanks
        Files.writeString(app, "in=cafe\n");
        assertThatThrownBy(() -> verify(routes, "--prop=camel.component.properties.encoding= UTF-8"))
                .isInstanceOf(CliException.class)
                .hasMessageContaining("camel.component.properties.encoding= UTF-8 is not a charset of this JVM");
        assertThatThrownBy(() -> verify(routes, "--prop=camel.component.properties.encoding=UTF-8 "))
                .isInstanceOf(CliException.class)
                .hasMessageContaining("camel.component.properties.encoding=UTF-8  is not a charset of this JVM");
        Files.writeString(app, "camel.component.properties.encoding=UTF-8 \nin=caf\u00e9\n", StandardCharsets.UTF_8);
        assertThat(verify(routes)).isEqualTo(1);
        assertThat(printer.getOutput()).contains("Route    file:caf\u00e9 -> http:api");
        // the runtime trims spaces only: a tab stays, and is not a charset
        Files.writeString(app, "camel.component.properties.encoding=UTF-8\t\nin=cafe\n");
        assertThatThrownBy(() -> verify(routes)).isInstanceOf(CliException.class)
                .hasMessageContaining("camel.component.properties.encoding=UTF-8\t is not a charset of this JVM");
    }

    @Test
    void anEncodingThatCamelRunDoesNotReadTheFilesInIsNotFollowed(@TempDir Path dir) throws Exception {
        // no properties file: camel run starts with any encoding, as it reads no file in it
        String file = route(dir, "from(\"file:in\").to(\"http:api\");");
        assertThat(verify(file, "--prop=camel.component.properties.encoding=NOPE-1")).isEqualTo(1);
        assertThat(printer.getOutput()).contains("Route    file:in -> http:api").doesNotContain("Limits");
        // but not with an empty or blank one, which Camel Main refuses before it reads any file
        assertThatThrownBy(() -> verify(file, "--prop=camel.component.properties.encoding="))
                .isInstanceOf(CliException.class)
                .hasMessageContaining("camel.component.properties.encoding is empty, and camel run does not start");
        assertThatThrownBy(() -> verify(file, "--prop=camel.component.properties.encoding=   "))
                .isInstanceOf(CliException.class)
                .hasMessageContaining("camel.component.properties.encoding is empty, and camel run does not start");

        // a placeholder, which the runtime resolves and verify does not: the files stay in ISO-8859-1, and the setting
        // is a limit
        Files.writeString(dir.resolve("application.properties"),
                "camel.component.properties.encoding={{enc}}\nenc=UTF-8\nin=caf\u00e9\n", StandardCharsets.UTF_8);
        String routes = route(dir, "from(\"file:{{in}}\").to(\"http:api\");");
        verify(routes);
        assertThat(printer.getOutput()).contains("Route    file:caf\u00c3\u00a9 -> http:api")
                .contains("camel.component.properties.encoding: a setting of Camel that verify does not read");
    }

    @Test
    void aRouteFileInUtf16WithoutAByteOrderMarkIsNotUtf8(@TempDir Path dir) throws Exception {
        // UTF-16LE without a byte order mark is valid UTF-8, with a NUL after each ASCII character, so it was read as a file
        // without routes and was left out silently
        route(dir, "from(\"file:in\").to(\"http:api\");");
        Path xml = dir.resolve("routes.xml");
        Files.writeString(xml, """
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route>
                        <from uri="file:other"/>
                        <to uri="http:api"/>
                    </route>
                </routes>
                """, StandardCharsets.UTF_16LE);

        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput()).contains("routes.xml: a file that is not UTF-8, which verify does not read");
        assertThatThrownBy(() -> verify(xml.toString())).isInstanceOf(CliException.class)
                .hasMessageContaining("Cannot read routes.xml: a file that is not UTF-8");

        // UTF-16BE without a byte order mark, with the NUL first, and a file that starts with two NULs (UTF-32BE)
        Files.writeString(xml, "<routes/>\n", StandardCharsets.UTF_16BE);
        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput()).contains("routes.xml: a file that is not UTF-8, which verify does not read");
        Files.writeString(xml, "\0\0\0<routes/>\n", StandardCharsets.UTF_8);
        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput()).contains("routes.xml: a file that is not UTF-8, which verify does not read");
        assertThat(VerifyCommand.utf16("\0\0")).isTrue();
        assertThat(VerifyCommand.utf16("\0<")).isTrue();
        assertThat(VerifyCommand.utf16("<\0")).isTrue();
        assertThat(VerifyCommand.utf16("<r")).isFalse();
        assertThat(VerifyCommand.utf16("\0")).isFalse();

        // a NUL further on, which Java allows in a comment, is UTF-8 and is read
        Files.delete(xml);
        String nul = route(dir, "// a\0b\nfrom(\"file:in\").to(\"http:api\");");
        assertThat(verify(nul)).isEqualTo(1);
        assertThat(printer.getOutput()).contains("Route    file:in -> http:api").doesNotContain("not UTF-8");
    }

    private static boolean link(Path link, Path target) {
        try {
            Files.createSymbolicLink(link, target);
            return true;
        } catch (UnsupportedOperationException | IOException e) {
            return false;
        }
    }

    private String route(Path dir, String body) throws Exception {
        Path file = dir.resolve("R.java");
        Files.writeString(file, """
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @Override
                    public void configure() {
                %s
                    }
                }
                """.formatted(body.indent(8)));
        return file.toString();
    }

    @Test
    void errorHandlingAndInterceptorsOutsideTheRouteAreLimits(@TempDir Path dir) throws Exception {
        String file = route(dir, """
                onException(Exception.class).handled(true);
                interceptSendToEndpoint("http:*").skipSendToOriginalEndpoint().to("log:skip");
                onCompletion().to("http:done");
                interceptFrom().to("log:in");
                from("file:in").to("http:api");
                """);

        assertThat(verify(file)).isZero();
        assertThat(printer.getOutput())
                // the route line has only the steps of the route
                .contains("Route    file:in -> http:api\n")
                .contains("Limits   onException of the route builder: it applies to all its routes")
                .contains("interceptSendToEndpoint of the route builder")
                .contains("onCompletion of the route builder")
                .contains("interceptFrom of the route builder")
                .contains("NoLoss              n/a");
        assertThat(verify(file, "--strict")).isEqualTo(1);

        for (String handler : List.of(
                "errorHandler(deadLetterChannel(\"log:dead\"));\nfrom(\"file:in\").to(\"http:api\");",
                "from(\"file:in\").errorHandler(noErrorHandler()).to(\"http:api\");")) {
            assertThat(verify(route(dir, handler))).isZero();
            assertThat(printer.getOutput())
                    .contains("Limits   errorHandler of the route or its builder: the models have the default error"
                              + " handler only");
        }
        assertThat(verify(route(dir, "from(\"file:in\").routeConfigurationId(\"cfg\").to(\"http:api\");"))).isZero();
        assertThat(printer.getOutput()).contains("Limits   routeConfigurationId=cfg: the onException, onCompletion");
    }

    @Test
    void anErrorHandlerOfTheXmlDslIsALimit(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("r.xml");
        Files.writeString(file, """
                <camel>
                    <bean name="dlc" type="org.apache.camel.builder.DeadLetterChannelBuilder"/>
                    <route errorHandlerRef="dlc">
                        <from uri="file:in"/>
                        <to uri="http:api"/>
                    </route>
                </camel>
                """);

        assertThat(verify(file.toString())).isZero();
        assertThat(printer.getOutput()).contains("Limits   errorHandler of the route or its builder");
    }

    @Test
    void aWireTapIsNotASend(@TempDir Path dir) throws Exception {
        assertThat(verify(route(dir, "from(\"file:in\").wireTap(\"http:tap\").to(\"http:api\");"))).isZero();
        assertThat(printer.getOutput())
                .contains("Route    file:in -> wireTap(http:tap) -> http:api")
                .contains("Limits   wireTap(http:tap): a wire tap sends a copy of the message on another thread");
    }

    @Test
    void yamlRoutesAreNotReadAndMayConfigureTheOthers(@TempDir Path dir) throws Exception {
        route(dir, "from(\"file:in\").to(\"http:api\");");
        Files.writeString(dir.resolve("config.camel.yaml"), "- routeConfiguration:\n    onException: []\n");

        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput())
                .contains("Limits   config.camel.yaml: YAML files are not read by verify yet, and one may hold routes or"
                          + " a route configuration")
                .contains("Not checked:\n  config.camel.yaml: YAML files are not read by verify yet");
        assertThat(verify(dir.toString(), "--strict")).isEqualTo(1);

        Files.delete(dir.resolve("R.java"));
        assertThatThrownBy(() -> verify(dir.toString())).isInstanceOf(CliException.class)
                .hasMessageContaining("(YAML routes are not read by verify yet)");
    }

    @Test
    void optionsGivenAsObjectsAreReadOrLimits(@TempDir Path dir) throws Exception {
        // the aggregation strategy of a split, and an executor service, change what the split does
        assertThat(verify(route(dir, """
                from("file:in").split(body(), new MyStrategy()).to("http:api");
                """))).isZero();
        assertThat(printer.getOutput()).contains("new MyStrategy(): an object created in the route, which verify cannot"
                                                 + " read");
        assertThat(verify(route(dir, """
                from("file:in").split(body()).executorService(java.util.concurrent.Executors.newFixedThreadPool(2))
                    .to("http:api");
                """))).isZero();
        assertThat(printer.getOutput()).contains("Limits   split(${body}): executorService: ");
        // a repository of a class the model does not know could be persistent or not: both answers
        assertThat(verify(route(dir, """
                from("file:in").aggregate(header("k")).aggregationRepository(new MyRepo()).completionSize(2)
                    .to("http:api");
                """))).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits")
                .contains("Assumed  #class:MyRepo of aggregate(${header.k}) of route 1 is persistent or in memory");
        // the aggregation strategy is an assumption of the aggregator model, in either form
        assertThat(verify(route(dir, """
                from("file:in").aggregate(header("k"), new MyStrategy()).completionSize(2).to("http:api");
                """))).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits");
        // a repository object of a class of the list is read by its class
        assertThat(verify(route(dir, """
                from("file:in")
                    .idempotentConsumer(body(), new org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository())
                    .to("http:api");
                """))).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits")
                .contains("#class:org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository of")
                .contains("is in memory");
    }

    @Test
    void namesARemoteSystemWithoutItsSecretsAndApartFromAnother(@TempDir Path dir) throws Exception {
        String file = route(dir, """
                from("file:in").to("sftp://bob:tiger@host/dir?password=tiger").to("http:api?op=a").to("http:api?op=b");
                """);

        verify(file);
        assertThat(printer.getOutput()).doesNotContain("tiger")
                .contains("Route    file:in -> sftp://bob:xxxxxx@host/dir -> http:api?op=a -> http:api?op=b")
                .contains("sftp://bob:xxxxxx@host/dir, http:api?op=a and http:api?op=b are remote sends");
        verify(file, "--json");
        assertThat(printer.getOutput()).doesNotContain("tiger").contains("bob:xxxxxx@host");
    }

    @Test
    void aCallThatDoesNotFailOnAnErrorStatusIsALimit(@TempDir Path dir) throws Exception {
        assertThat(verify(route(dir, "from(\"file:in\").to(\"https:api?throwExceptionOnFailure=false\");"))).isZero();
        assertThat(printer.getOutput()).contains("Limits   https:api: throwExceptionOnFailure=false: a failed call may"
                                                 + " not fail the exchange");
    }

    @Test
    void resolvesOnlyThePlaceholdersOfTheProperties(@TempDir Path dir) throws Exception {
        String file = route(dir, """
                from("file:in?noop={{env:NOOP:false}}").to("seda:a?size={{?size}}&timeout={{t:0}}");
                from("seda:a").to("http:api");
                """);

        // a function of the properties component reads what is outside the files, so it stays
        verify(file, "--prop=size=5");
        assertThat(printer.getOutput())
                .contains("file:in?noop={{env:NOOP:false}} -> seda:a?size=5&timeout=0")
                .contains("noop={{env:NOOP:false}}: not true or false");
        verify(file);
        assertThat(printer.getOutput()).contains("seda:a?size={{?size}}&timeout=0");
    }

    @Test
    void theGuaranteeNeedsBothOfItsProperties() throws Exception {
        verify(DIR + "JpaIdempotentRoute.java", "--check=NoLoss");
        assertThat(printer.getOutput()).doesNotContain("Guarantee").doesNotContain("Other settings");
        verify(DIR + "JpaIdempotentRoute.java", "--check=NoLoss", "--json");
        assertThat(printer.getOutput()).doesNotContain("guarantee");
    }

    @Test
    void saysWhenNoStepHasAModel(@TempDir Path dir) throws Exception {
        verify(route(dir, "from(\"timer:t\").to(\"http:api\");"));
        assertThat(printer.getOutput()).contains("Models   http:api is a remote send\n")
                .contains("A message can be lost before");
    }

    @Test
    void whatTheParserDoesNotReadOutsideTheRoutesIsALimitOfAllOfThem(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        Files.writeString(file, """
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @Override
                    public void configure() {
                        configureErrors();
                        from("file:a").to("http:a");
                        from("file:b").to("http:b");
                    }

                    private void configureErrors() {
                        errorHandler(deadLetterChannel("log:dead"));
                    }
                }
                """);

        assertThat(verify(file.toString(), "--json")).isZero();
        JsonArray reports = array(Jsoner.deserialize(printer.getOutput()), "reports");
        assertThat(reports).hasSize(2).allSatisfy(r -> assertThat(array(r, "limits")).singleElement().asString()
                .startsWith("R.java: configureErrors() (line 6): not a DSL method"));
    }

    @Test
    void aFailureOptionOfAnyHttpSendIsReadOrALimit(@TempDir Path dir) throws Exception {
        for (String send : List.of(
                "toD(\"http:api/${header.id}?throwExceptionOnFailure=false\")",
                "to(\"undertow:http://host/api?throwExceptionOnFailure=false\")",
                "to(\"vertx-http:http://host/api?throwExceptionOnFailure=false\")")) {
            assertThat(verify(route(dir, "from(\"file:in\")." + send + ";"))).isZero();
            assertThat(printer.getOutput()).contains(": throwExceptionOnFailure=false: a failed call may not fail");
        }
        assertThat(verify(route(dir, "from(\"file:in\").to(\"http:api?throwExceptionOnFailure={{teof}}\");"))).isZero();
        assertThat(printer.getOutput()).contains("throwExceptionOnFailure={{teof}}: a failed call may not fail");
        assertThat(verify(route(dir, "from(\"file:in\").to(\"http:api?throwExceptionOnFailure={{teof}}\");"),
                "--prop=teof=true")).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits");
        // on the URI whatever the catalog says, as a component may hand it on: rest gives it to http
        for (String send : List.of("jms:q", "rest:get:hello?host=http://localhost:8080&producerComponentName=http")) {
            String uri = send + (send.contains("?") ? "&" : "?") + "throwExceptionOnFailure=false";
            assertThat(verify(route(dir, "from(\"file:in\").to(\"" + uri + "\");"))).as(send).isZero();
            assertThat(printer.getOutput()).as(send).contains(": throwExceptionOnFailure=false: a failed call may not");
        }
    }

    @Test
    void readsTheClassOfARepositoryObjectAsTheSourceWritesIt(@TempDir Path dir) throws Exception {
        // not the class of Camel with the same simple name: both answers
        assertThat(verify(route(dir, """
                from("file:in").idempotentConsumer(body(), new com.acme.MemoryIdempotentRepository()).to("http:api");
                """))).isEqualTo(1);
        assertThat(printer.getOutput()).contains("#class:com.acme.MemoryIdempotentRepository of")
                .contains("both are checked (class MemoryIdempotentRepository, from the #class: reference, is not one");
        // a known static factory
        verify(route(dir, """
                from("file:in")
                    .idempotentConsumer(body(), MemoryIdempotentRepository.memoryIdempotentRepository(200))
                    .to("http:api");
                """));
        assertThat(printer.getOutput())
                .contains("#class:org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository of")
                .contains("is in memory");
        // a variable is a bean that the route files do not declare
        verify(route(dir, """
                from("file:in").idempotentConsumer(body(), repo).to("http:api");
                """));
        assertThat(printer.getOutput()).contains("Assumed  repo is persistent or in memory, both are checked");
    }

    @Test
    void everyYamlFileStopsTheCheckButTheConfigurationOfARuntime(@TempDir Path dir) throws Exception {
        route(dir, "from(\"file:in\").to(\"http:api\");");
        Files.writeString(dir.resolve("application.yml"), "server:\n  port: 8080\n");

        assertThat(verify(dir.toString())).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Not checked").contains("NoDuplicateEffect   FAILED");

        // any other YAML file, whatever it looks like, may hold routes
        for (String yaml : List.of(
                "\uFEFF- route:\n    from:\n      uri: file:x\n", "[{route: {from: {uri: \"file:x\"}}}]\n",
                "kind: ConfigMap\ndata:\n  routes.yaml: |\n    - route:\n", "# only a comment\n")) {
            Files.writeString(dir.resolve("routes.yaml"), yaml);
            assertThat(verify(dir.toString())).isZero();
            assertThat(printer.getOutput()).contains("Limits   routes.yaml: YAML files are not read by verify yet");
        }
        Files.delete(dir.resolve("routes.yaml"));
        // the Camel settings of a runtime in YAML are not read
        Files.writeString(dir.resolve("application.yml"),
                "camel:\n  component:\n    http:\n      throw-exception-on-failure: false\n");
        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput()).contains("Limits   application.yml: Camel settings in YAML are not read");
    }

    @Test
    void filesThatAreNotRoutesStopTheCheckWhenTheyMayConfigureCamel(@TempDir Path dir) throws Exception {
        route(dir, "from(\"file:in\").to(\"http:api\");");
        // a bean of the routes is taken as the models say
        Files.writeString(dir.resolve("MyProcessor.java"), """
                public class MyProcessor implements org.apache.camel.Processor {
                    public void process(org.apache.camel.Exchange exchange) {
                    }
                }
                """);
        assertThat(verify(dir.toString())).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits");

        Files.writeString(dir.resolve("Config.java"), """
                public class Config implements org.apache.camel.main.CamelConfiguration {
                    public void configure(org.apache.camel.CamelContext context) {
                    }
                }
                """);
        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput()).contains("Limits   Config.java: a Java class that is not a route builder");
        Files.delete(dir.resolve("Config.java"));

        Files.writeString(dir.resolve("camel-context.xml"), """
                <beans xmlns="http://www.springframework.org/schema/beans">
                    <camelContext xmlns="http://camel.apache.org/schema/spring"/>
                </beans>
                """);
        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput()).contains("Limits   camel-context.xml: an XML file with Camel content");
        Files.delete(dir.resolve("camel-context.xml"));

        // a properties file that is not read: the one next to the first file is
        Files.createDirectories(dir.resolve("conf"));
        Files.writeString(dir.resolve("conf/application.properties"), "camel.component.http.throwExceptionOnFailure=false\n");
        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput()).contains("Limits   conf/application.properties: a properties file in the directories"
                                                 + " given that is not read");
        assertThat(verify(dir.toString(), "--properties=" + dir.resolve("conf/application.properties"))).isZero();
        assertThat(printer.getOutput())
                .contains("camel.component.http.throwExceptionOnFailure=false: a failed call may not fail the exchange");
    }

    @Test
    void statementsOfTheRouteBuilderThatAreNotRoutesAreLimitsOfAllRoutes(@TempDir Path dir) throws Exception {
        for (String statement : List.of(
                "super.configure();", "ErrorConfig.apply(this);", "org.acme.ErrorConfig.apply(this);",
                "errors.apply(this);", "new ErrorConfig().apply(this);", "Object o = helper(this);",
                "getContext().getComponent(\"http\").setLazyStartProducer(true);", "if (helper()) { }")) {
            Path other = dir.resolve("Other.java");
            Files.writeString(other, """
                    import org.apache.camel.builder.RouteBuilder;

                    public class Other extends RouteBuilder {
                        public void configure() {
                            from("file:b").to("http:b");
                        }
                    }
                    """);
            route(dir, statement + "\nfrom(\"file:a\").to(\"http:a\");");
            assertThat(verify(dir.toString())).as(statement).isZero();
            // the routes of the other file too, as the statement may configure the CamelContext
            assertThat(printer.getOutput()).as(statement).doesNotContain("FAILED")
                    .doesNotContain("  ok  ").contains("Limits   R.java: ");
        }
        // plain values and blocks are no reason to stop
        route(dir, """
                String uri = "file:" + "a";
                int count = 2;
                if (count > 1) {
                    from(uri).to("http:a");
                }
                """);
        assertThat(verify(dir.resolve("R.java").toString())).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits");
    }

    @Test
    void aSchemeThatIsNotALiteralIsNotModelled(@TempDir Path dir) throws Exception {
        for (String send : List.of(
                "toD(\"${header.scheme}:api?throwExceptionOnFailure=false\")", "toD(\"{{scheme}}:api\")",
                "to(\"{{target}}\")")) {
            assertThat(verify(route(dir, "from(\"file:in\")." + send + ";"))).as(send).isZero();
            assertThat(printer.getOutput()).as(send).contains("NoLoss              n/a");
        }
        assertThat(printer.getOutput()).contains("to({{target}}): the scheme is not a literal");
        assertThat(verify(route(dir, "from(\"file:in\").to(\"{{target}}\");"), "--prop=target=http:api")).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits");
        assertThat(verify(route(dir, "from(\"{{input}}\").to(\"http:api\");"))).isZero();
        assertThat(printer.getOutput()).contains("from({{input}}): the scheme is not a literal");
    }

    @Test
    void whatMayKeepAFailedCallFromFailingIsALimit(@TempDir Path dir) throws Exception {
        // a component the catalog does not know is a limit, whatever its options
        assertThat(verify(route(dir, "from(\"file:in\").to(\"acme-http:api\");"))).isZero();
        assertThat(printer.getOutput())
                .contains("acme-http:api: a component the catalog does not know, so verify does not know what it does");
        assertThat(verify(route(dir, "from(\"file:in\").to(\"http:api?okStatusCodeRange=200-599\");"))).isZero();
        assertThat(printer.getOutput()).contains("okStatusCodeRange=200-599: a failed call may not fail");
        // the option of the component
        String file = route(dir, "from(\"file:in\").to(\"graphql:http://host/api\");");
        assertThat(verify(file, "--prop=camel.component.graphql.throw-exception-on-failure=false")).isZero();
        assertThat(printer.getOutput())
                .contains("camel.component.graphql.throwExceptionOnFailure=false: a failed call may not fail");
        assertThat(verify(file, "--prop=camel.component.graphql.throwExceptionOnFailure=true")).isEqualTo(1);
        // a bean with the name of the component may be the component
        assertThat(verify(file, "--prop=camel.beans.graphql=#class:com.acme.MyGraphql")).isZero();
        assertThat(printer.getOutput()).contains("camel.beans.graphql: a bean with the name of the component");
    }

    @Test
    void optionsAndSettingsTheModelsDoNotReadAreLimits(@TempDir Path dir) throws Exception {
        for (String route : List.of(
                "from(\"file:in?bridgeErrorHandler=true\").to(\"http:api\");",
                "from(\"file:in\").to(\"seda:q?concurrentConsumers=2\");\nfrom(\"seda:q\").to(\"http:api\");",
                "from(\"file:in\").to(\"direct:d?exchangePattern=InOnly\");\nfrom(\"direct:d\").to(\"http:api\");",
                "from(\"file:in\").to(\"http:api\").disabled();",
                "from(\"file:in\").autoStartup(false).to(\"http:api\");",
                "from(\"file:in\").toD(\"http:api\").ignoreInvalidEndpoint();",
                "from(\"file:in\").to(\"http:api\").variableSend(\"v\");")) {
            assertThat(verify(route(dir, route))).as(route).isZero();
            assertThat(printer.getOutput()).as(route).contains("Limits").doesNotContain("FAILED");
        }
        assertThat(verify(route(dir, "from(\"file:in\").to(\"http:api\");"),
                "--prop=camel.component.file.bridgeErrorHandler=true")).isZero();
        assertThat(printer.getOutput()).contains("camel.component.file.bridgeErrorHandler=true: an option of the file"
                                                 + " component");
    }

    @Test
    void anAnonymousRepositoryClassIsNotTheClassItExtends(@TempDir Path dir) throws Exception {
        assertThat(verify(route(dir, """
                from("file:in")
                    .idempotentConsumer(body(),
                        new org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository() { })
                    .to("http:api");
                """))).isEqualTo(1);
        assertThat(printer.getOutput()).contains("MemoryIdempotentRepository(){} is persistent or in memory,")
                .contains("both are checked");
    }

    @Test
    void componentsThatHandTheMessageToRoutesOfTheSameCamelAreNotRemoteSends(@TempDir Path dir) throws Exception {
        for (String route : List.of(
                "from(\"file:in\").to(\"kamelet:my-sink\");", "from(\"file:in\").to(\"ref:myEndpoint\");",
                "from(\"file:in\").to(\"controlbus:route?routeId=x&action=stop\");",
                "from(\"file:in\").to(\"stub:http:api\");", "from(\"file:in\").toD(\"kamelet:${header.k}\");",
                "from(\"kamelet:source\").to(\"http:api\");")) {
            assertThat(verify(route(dir, route))).as(route).isZero();
            assertThat(printer.getOutput()).as(route).contains("Limits").contains("NoLoss              n/a");
        }
        assertThat(printer.getOutput()).contains("from(kamelet:source): a kamelet runs the route of its template");
        // a mock endpoint only keeps the messages of a test
        assertThat(verify(route(dir, "from(\"file:in\").to(\"mock:out\");"))).isZero();
        assertThat(printer.getOutput()).doesNotContain("Limits").contains("NoLoss              ok");
    }

    @Test
    void optionsOfASendToDirectThatActWithoutAConsumerAreLimits(@TempDir Path dir) throws Exception {
        for (String option : List.of("failIfNoConsumers=false", "block=false", "timeout=10")) {
            assertThat(verify(route(dir, "from(\"file:in\").to(\"direct:a?" + option + "\");\n"
                                         + "from(\"direct:a\").to(\"http:api\");")))
                    .as(option).isZero();
            assertThat(printer.getOutput()).as(option).contains("direct:a: " + option + ": the direct model has the"
                                                                + " default");
        }
        assertThat(verify(route(dir, "from(\"file:in\").to(\"direct:a?failIfNoConsumers=true&synchronous=true\");\n"
                                     + "from(\"direct:a\").to(\"http:api\");")))
                .isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits");
    }

    @Test
    void aProjectIsReadAsItsRuntimeReadsIt(@TempDir Path dir) throws Exception {
        Path java = Files.createDirectories(dir.resolve("src/main/java/org/acme"));
        Path resources = Files.createDirectories(dir.resolve("src/main/resources"));
        Files.writeString(java.resolve("R.java"), """
                package org.acme;

                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @Override
                    public void configure() {
                        // only a log line, "RouteBuilder" in a comment and a string is not code
                        log.info("starting the RouteBuilder");
                        System.out.println("starting");
                        from("file:in").to("http:api");
                    }
                }
                """);
        // a main class that only runs Camel Main with the route builder, and a bean that names Component in a comment
        Files.writeString(java.resolve("MyApp.java"), """
                package org.acme;

                import org.apache.camel.main.Main;

                public class MyApp {
                    public static void main(String[] args) throws Exception {
                        Main main = new Main();
                        main.configure().addRoutesBuilder(R.class);
                        main.run(args);
                    }
                }
                """);
        Files.writeString(java.resolve("MyBean.java"), """
                package org.acme;

                /** A Component of the system, as a "CamelContext" would say. */
                public class MyBean {
                }
                """);
        Files.writeString(resources.resolve("application.properties"), "camel.main.name=demo\nhttp.host=api\n");
        for (Path given : List.of(dir, dir.resolve("src"), dir.resolve("src/main"), dir.resolve("src/main/java"))) {
            assertThat(verify(given.toString())).as(given.toString()).isEqualTo(1);
            assertThat(printer.getOutput()).as(given.toString()).doesNotContain("Limits");
        }
        // a setting of Camel Main that may change which routes run
        Files.writeString(resources.resolve("application.properties"), "camel.main.routes-include-pattern=camel/*\n");
        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput())
                .contains("Limits   camel.main.routes-include-pattern: a setting of Camel that verify does not read");
        Files.writeString(resources.resolve("application.properties"), "camel.main.name=demo\n");
        // a main class that does more, or adds a route builder that is not read
        for (String statement : List.of(
                "main.configure().addRoutesBuilder(Other.class);", "main.bind(\"x\", new MyBean());")) {
            Files.writeString(java.resolve("MyApp.java"), """
                    package org.acme;

                    import org.apache.camel.main.Main;

                    public class MyApp {
                        public static void main(String[] args) throws Exception {
                            Main main = new Main();
                            main.configure().addRoutesBuilder(R.class);
                            %s
                            main.run(args);
                        }
                    }
                    """.formatted(statement));
            assertThat(verify(dir.toString())).as(statement).isZero();
            assertThat(printer.getOutput()).as(statement).contains("Limits   src/main/java/org/acme/MyApp.java: a Java"
                                                                   + " class that is not a route builder");
        }
        // a logging call that runs a method of the builder is a statement that is not read
        Files.writeString(java.resolve("MyApp.java"), "package org.acme;\n");
        Files.writeString(java.resolve("R.java"), Files.readString(java.resolve("R.java"))
                .replace("log.info(\"starting the RouteBuilder\");", "log.info(helper());"));
        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput()).contains("Limits   src/main/java/org/acme/R.java: log.info(helper());");
    }

    @Test
    void anObjectMadeByAMethodOfTheBuilderIsALimit(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        Files.writeString(file, """
                import static %s.memoryIdempotentRepository;

                import org.apache.camel.Processor;
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @Override
                    public void configure() {
                        from("file:other").to("http:other");
                        from("file:in").process(helper()).to("http:api");
                    }

                    Processor helper() {
                        onException(Exception.class).handled(true);
                        return exchange -> {
                        };
                    }
                }
                """.formatted(MemoryIdempotentRepository.class.getName()));
        // the method runs while the routes are built, and may change any of them
        assertThat(verify(file.toString())).isZero();
        assertThat(printer.getOutput()).contains("helper(): not a DSL method").doesNotContain("FAILED")
                .doesNotContain("  ok  ")
                .contains("Limits   R.java: helper() (line 10): code of the route builder that runs while the routes");
        // a method imported by name is not one of the builder, and a lambda runs when a message comes
        Files.writeString(file, Files.readString(file)
                .replace(".process(helper())",
                        ".idempotentConsumer(body(), memoryIdempotentRepository(200)).process(e -> helper())"));
        assertThat(verify(file.toString())).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits");
    }

    @Test
    void settingsThatNameCamelAreLimitsButAFewThatChangeNothing(@TempDir Path dir) throws Exception {
        String file = route(dir, "from(\"file:in\").to(\"http:api\");");
        for (String setting : List.of(
                "camel.beans.audit=#class:com.acme.SwallowingInterceptStrategy",
                "camel.component.properties.location=file:/etc/app/override.properties",
                "camel.component.Properties.location=file:/etc/app/override.properties", "camel.main.tracing=true",
                "camel.main.DURATIONMAXSECONDS=5", "camel.main.duration-max-seconds=5", "camel.management.sendEnabled=true",
                "camel.server.mcpEnabled=true", "camel.debug.enabled=true", "camel.routecontroller.enabled=true",
                "quarkus.camel.routes-discovery.exclude-patterns=x", "%dev.greeting=hello", "camel.springboot.name=x")) {
            String key = setting.substring(0, setting.indexOf('='));
            assertThat(verify(file, "--prop=" + setting)).as(setting).isZero();
            assertThat(printer.getOutput()).as(setting).contains("Limits   " + key + ": a setting of Camel that verify")
                    .doesNotContain(setting.substring(setting.indexOf('=')));
        }
        assertThat(verify(file, "--prop=camel.main.name=demo", "--prop=camel.main.duration-max-messages=0",
                "--prop=camel.component.seda.queueSize=2", "--prop=greeting=hello")).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits");
    }

    @Test
    void aComponentTheCatalogDoesNotKnowAndBrowseAreLimits(@TempDir Path dir) throws Exception {
        for (String route : List.of(
                "from(\"file:in\").to(\"vm:x\");", "from(\"file:in\").toD(\"acme:x\");",
                "from(\"acme:x\").to(\"http:api\");", "from(\"file:in\").to(\"browse:x\");",
                "from(\"browse:x\").to(\"http:api\");")) {
            assertThat(verify(route(dir, route))).as(route).isZero();
            assertThat(printer.getOutput()).as(route).contains("Limits").contains("NoLoss              n/a");
        }
        assertThat(printer.getOutput()).contains("from(browse:x): the browse component hands messages between routes");
    }

    @Test
    void onlyALoggerLogsAndAFieldThatRunsCodeIsALimit(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        for (String field : List.of(
                "", "private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(R.class);")) {
            Files.writeString(file, """
                    import org.apache.camel.builder.RouteBuilder;

                    public class R extends RouteBuilder {
                        %s

                        @Override
                        public void configure() {
                            log.info("starting");
                            from("file:in").to("http:api");
                        }
                    }
                    """.formatted(field));
            assertThat(verify(file.toString())).as(field).isEqualTo(1);
            assertThat(printer.getOutput()).as(field).doesNotContain("Limits");
        }
        for (String[] code : List.of(
                // a field named log that is not a logger
                new String[] { "private final Helper log = new Helper();", "log.info(\"starting\");" },
                // a lambda a logger may call at once
                new String[] { "", "log.info(\"x {}\", () -> 1);" },
                // a field whose value runs code when the builder is made, used or not
                new String[] { "private final Helper h = new Helper(this);", "" })) {
            Files.writeString(file, """
                    import org.apache.camel.builder.RouteBuilder;

                    public class R extends RouteBuilder {
                        %s

                        @Override
                        public void configure() {
                            %s
                            from("file:in").to("http:api");
                        }
                    }
                    """.formatted(code[0], code[1]));
            assertThat(verify(file.toString())).as(code[0] + code[1]).isZero();
            assertThat(printer.getOutput()).as(code[0] + code[1]).contains("Limits   R.java: ");
        }
    }

    @Test
    void anAnonymousClassAndAnExpressionOfTheDslAreNoCodeOfTheBuilder(@TempDir Path dir) throws Exception {
        for (String object : List.of(
                "new org.apache.camel.Processor() {\n    public void process(org.apache.camel.Exchange e) throws"
                                     + " Exception {\n        e.getIn().setBody(\"x\");\n    }\n}",
                "new com.acme.MyProcessor(header(\"x\"))")) {
            assertThat(verify(route(dir, "from(\"file:in\").process(" + object + ").to(\"http:api\");")))
                    .as(object).isEqualTo(1);
            assertThat(printer.getOutput()).as(object).doesNotContain("Limits");
        }
        for (String object : List.of(
                "new com.acme.MyProcessor(getContext())", "new com.acme.MyProcessor(this)",
                "new org.apache.camel.Processor() {\n    { helper(); }\n    public void process(org.apache.camel.Exchange"
                                                                                            + " e) {\n    }\n}",
                "new com.acme.Init() {\n    public void init() {\n    }\n}.init()",
                // an anonymous class of a class (or of an interface verify does not load): its constructor may call a
                // method the anonymous class overrides
                "new com.acme.Names() {\n    void names() {\n    }\n}")) {
            assertThat(verify(route(dir, "from(\"file:in\").process(" + object + ").to(\"http:api\");")))
                    .as(object).isZero();
            assertThat(printer.getOutput()).as(object).contains("code of the route builder that runs");
        }
    }

    /** A route builder with the members given and the statements of configure() given. */
    private static String builder(Path dir, String members, String configure) throws Exception {
        Path file = dir.resolve("R.java");
        Files.writeString(file, """
                import java.util.Optional;
                import java.util.function.Function;
                import java.util.function.Supplier;

                import org.apache.camel.AggregationStrategy;
                import org.apache.camel.Exchange;
                import org.apache.camel.Processor;
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                %s
                    @Override
                    public void configure() {
                %s
                    }
                }
                """.formatted(members.indent(4), configure.indent(8)));
        return file.toString();
    }

    /** A lambda of the file that changes the first route while the routes are built, when it is called. */
    private static final String CHANGES_ROUTES = """
            private final Supplier<Processor> bad = () -> {
                getRouteCollection().getRoutes().get(0).errorHandler(deadLetterChannel("log:dead"));
                return e -> {
                };
            };
            """;

    @Test
    void aLambdaOrFieldOfTheFileThatOnlyMakesAnObjectIsRead(@TempDir Path dir) throws Exception {
        for (String[] code : List.of(
                // limits before: this.p and this.s only read a field of the file
                new String[] { "private final Processor p = e -> {\n};", "this.p" },
                new String[] { "private final Supplier<Processor> s = () -> e -> {\n};", "this.s.get()" },
                // read before, and still
                new String[] { "private final Supplier<Processor> s = () -> e -> e.getIn().setBody(\"x\");", "s.get()" },
                new String[] {
                        "private final Function<String, Processor> f = n -> new com.acme.HeaderProcessor(n, \"a\");",
                        "f.apply(\"b\")" },
                new String[] { "", "new com.acme.Delay(java.util.concurrent.TimeUnit.SECONDS.toMillis(1))" },
                new String[] { "", "new com.acme.Wrapper(e -> log.info(\"{}\", e.getIn().getBody()))" })) {
            assertThat(verify(builder(dir, code[0], "from(\"file:in\").process(" + code[1] + ").to(\"http:api\");")))
                    .as(code[0] + code[1]).isEqualTo(1);
            assertThat(printer.getOutput()).as(code[0] + code[1]).doesNotContain("Limits").contains("Assumed  process(");
        }
        // a local of configure()
        assertThat(verify(builder(dir, "", """
                final Supplier<Processor> s = () -> e -> {
                };
                from("file:in").process(s.get()).to("http:api");"""))).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits");
    }

    @Test
    void aLambdaOfTheFileThatRunsCodeOrIsReachedThroughAValueStaysALimit(@TempDir Path dir) throws Exception {
        for (String[] code : List.of(
                // the lambda runs while the routes are built, and changes them
                new String[] { "", "bad.get()" },
                new String[] { "", "this.bad.get()" },
                new String[] { "", "bad.<Processor> get()" },
                new String[] { "private final Processor p = e -> {\n};", "p != null ? p : bad.get()" },
                // the lambda given to a call of the JDK or of another lambda, which may run it
                new String[] { "", "Optional.of(bad).get().get()" },
                new String[] { "", "java.util.Objects.requireNonNull(bad).get()" },
                new String[] { "", "java.util.List.of(bad).get(0).get()" },
                new String[] { "", "Optional.ofNullable(bad).map(Supplier::get).orElse(null)" },
                new String[] { "", "Function.<Supplier<Processor>> identity().apply(bad).get()" },
                new String[] { "", "new com.acme.Wrap(bad)" },
                new String[] { "private final Function<Supplier<Processor>, Processor> f = x -> x.get();", "f.apply(bad)" },
                new String[] { "private final Supplier<Supplier<Processor>> ss = () -> bad;", "ss.get().get()" },
                new String[] { "private final Supplier<Processor> s = () -> Optional.of(bad).get().get();", "s.get()" },
                // a pattern variable of the same name as a field that only makes an object: either may be the one called
                new String[] {
                        "private final Supplier<Processor> s = () -> e -> {\n};\nprivate final Object o = bad;",
                        "o instanceof Supplier<?> s ? (Processor) s.get() : null" },
                new String[] {
                        "private final Supplier<Processor> s = () -> e -> {\n};\nprivate final Object o = bad;\n"
                               + "private final Supplier<Processor> t = () -> o instanceof Supplier<?> s"
                               + " ? (Processor) s.get() : null;",
                        "t.get()" },
                // a lambda that is not only making an object, a field that is not final, a value from elsewhere
                new String[] {
                        "private int count;\nprivate final Supplier<Processor> s = () -> new com.acme.Counted(count++);",
                        "s.get()" },
                new String[] {
                        "private final Supplier<Processor> s = () -> new com.acme.Builder().with(1).build();", "s.get()" },
                new String[] { "private Supplier<Processor> s = () -> e -> {\n};", "s.get()" },
                new String[] { "private final Supplier<Processor> s = com.acme.Procs.SUPPLIER;", "s.get()" },
                new String[] { "", "com.acme.Procs.SUPPLIER.get()" },
                new String[] { "", "org.apache.camel.example.Procs.SUPPLIER.get()" },
                new String[] { "", "((Supplier<Processor>) (Object) bad).get()" },
                // a field of the route builder that the source does not declare
                new String[] { "", "this.routeCollection" },
                // a field of the source named as the logger of the route builder
                new String[] { "private final Supplier<Processor> log = bad;", "new com.acme.Wrap(log.get())" },
                // a method of a class of the file, which may call the builder
                new String[] {
                        "class Inner {\n    Processor make() {\n        return e -> {\n        };\n    }\n}",
                        "new Inner().make()" })) {
            String file
                    = builder(dir, CHANGES_ROUTES + code[0], "from(\"file:in\").process(" + code[1] + ").to(\"http:api\");");
            assertThat(verify(file)).as(code[0] + code[1]).isZero();
            assertThat(printer.getOutput()).as(code[0] + code[1])
                    .contains("Limits   R.java: ").contains("code of the route builder");
        }
        // a field of another file imported by name or with *, or a class of the project in a package of Camel
        for (String[] code : List.of(
                new String[] { "import static com.acme.Procs.SUPPLIER;\n", "", "SUPPLIER.get()" },
                new String[] { "import static com.acme.Procs.*;\n", "", "SUPPLIER.get()" },
                new String[] {
                        "import static com.acme.Procs.*;\n", "private final Supplier<Processor> s = () -> SUPPLIER.get();",
                        "s.get()" },
                new String[] { "import org.apache.camel.example.Procs;\n", "", "Procs.SUPPLIER.get()" },
                // the name of a parameter of a lambda is that parameter only in the lambda
                new String[] {
                        "import static com.acme.Procs.S;\n", "",
                        "Optional.of(1).map(S -> (Processor) e -> {\n}).isPresent() ? S.get() : null" })) {
            Path file = Path.of(builder(dir, code[1], "from(\"file:in\").process(" + code[2] + ").to(\"http:api\");"));
            Files.writeString(file, code[0] + Files.readString(file));
            assertThat(verify(file.toString())).as(code[0] + code[2]).isZero();
            assertThat(printer.getOutput()).as(code[0] + code[2]).contains("Limits   R.java: ");
        }
    }

    @Test
    void aFieldOfAnAnonymousClassOfAnInterfaceIsRead(@TempDir Path dir) throws Exception {
        String process = "public void process(Exchange e) {\n    e.getIn().setHeader(\"sep\", sep);\n}";
        for (String[] code : List.of(
                new String[] {
                        "private final Processor p = new Processor() {\n    private final String sep = \"}{\";\n\n"
                               + "    @Override\n" + process.indent(4) + "};",
                        "from(\"file:in\").process(p).to(\"http:api\");" },
                new String[] {
                        "private final AggregationStrategy a = new AggregationStrategy() {\n"
                               + "    public Exchange aggregate(Exchange oldExchange, Exchange newExchange) {\n"
                               + "        return newExchange;\n    }\n};",
                        "from(\"file:in\").to(\"http:api\");" },
                new String[] {
                        "", "final org.apache.camel.Processor p = new org.apache.camel.Processor() {\n"
                            + "    public void process(Exchange e) throws Exception {\n    }\n};\n"
                            + "from(\"file:in\").process(p).to(\"http:api\");" })) {
            assertThat(verify(builder(dir, code[0], code[1]))).as(code[0] + code[1]).isEqualTo(1);
            assertThat(printer.getOutput()).as(code[0] + code[1]).doesNotContain("Limits");
        }
        for (String[] code : List.of(
                // the constructor of a class of the project runs, and may call a method of the anonymous class
                new String[] { "", "com.acme.BaseProcessor", "" },
                new String[] { "", "org.apache.camel.support.service.ServiceSupport", "" },
                // code that runs when the object is made: an initializer, or a field whose value is not a literal
                new String[] { "", "Processor", "{\n    onException(Exception.class);\n}" },
                new String[] { "", "Processor", "static {\n    java.util.Locale.setDefault(java.util.Locale.ROOT);\n}" },
                new String[] {
                        CHANGES_ROUTES + "private final Supplier<Supplier<Processor>> ss = () -> bad;", "Processor",
                        "final Processor q = ss.get().get();" },
                new String[] { CHANGES_ROUTES, "Processor", "final Processor q = Optional.of(bad).get().get();" },
                new String[] { "private int count;", "Processor", "final int n = count++;" },
                new String[] {
                        "", "Processor", "final Object o = java.util.concurrent.Executors.newSingleThreadExecutor()"
                                         + ".submit(() -> System.out.println(\"x\"));" },
                // a class in the anonymous class
                new String[] { "", "Processor", "record X(int a) {\n    X {\n        System.out.println(\"x\");\n    }\n}" },
                new String[] { "", "Processor", "class Inner {\n}" })) {
            String field = code[0] + "\nprivate final Processor p = new " + code[1] + "() {\n" + code[2].indent(4)
                           + "\n    public void process(Exchange e) {\n    }\n};";
            assertThat(verify(builder(dir, field, "from(\"file:in\").to(\"http:api\");"))).as(field).isZero();
            assertThat(printer.getOutput()).as(field).contains("Limits   R.java: private final Processor p")
                    .contains("a statement");
        }
        // a method of the anonymous class called while the routes are built
        String file = builder(dir,
                "private final Processor p = new Processor() {\n    public void process(Exchange e) {\n"
                                   + "        onException(Exception.class);\n    }\n};",
                "from(\"file:in\").process(new com.acme.Wrapper(p.toString())).to(\"http:api\");");
        assertThat(verify(file)).isZero();
        assertThat(printer.getOutput()).contains("Limits   R.java: new com.acme.Wrapper(p.toString()) (line ");
    }

    /** The route of E7 with a step given, and nested.timeout=30000 in application.properties. */
    private static String nestedRoute(Path dir, String step) throws Exception {
        Files.writeString(dir.resolve("application.properties"), "nested.timeout=30000\n");
        Files.writeString(dir.resolve("R.java"), """
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @Override
                    public void configure() {
                        from("mina:tcp://localhost:9876?sync=true")
                                .to("seda:input");

                        from("seda:input")
                                .filter(header("nested").isNull())
                                    .setHeader("nested", constant(true))
                                    .to("seda:input?timeout={{nested.timeout}}")
                                .end()
                                %s
                                .to("bean:createResponse");
                    }
                }
                """.formatted(step));
        return dir.toString();
    }

    @Test
    void aChangeOfTheSystemPropertiesInTheRouteFileIsALimit(@TempDir Path dir) throws Exception {
        // a system property overrides application.properties: nested.timeout is 0 when the route runs, which deadlocks
        assertThat(verify(nestedRoute(dir, ".process(new com.acme.P(System.setProperty(\"nested.timeout\", \"0\")))"),
                "--bodies=1", "--crashes=0", "--failed-calls=0")).isZero();
        assertThat(printer.getOutput())
                .contains("Limits   R.java: System.setProperty: code that may change the system properties")
                .contains("NoDeadlock          n/a");
        // other writes on System, also of java.lang.System and through System::getProperties
        for (String expression : List.of(
                "java.util.Objects.requireNonNullElseGet(null, System::getProperties).setProperty(\"nested.timeout\", \"0\")",
                "java.lang.System.setProperty(2 < 3 ? \"nested.timeout\" : \"\", \"0\")",
                "java.lang.System.setProperty(\"nested.timeout\", constant(\"0\").toString().substring(9, 10))",
                "java . lang . System /* a comment */ . setProperty(\"nested.timeout\", \"0\")")) {
            assertThat(verify(nestedRoute(dir, ".process(new com.acme.P(" + expression + "))"), "--bodies=1",
                    "--crashes=0", "--failed-calls=0")).as(expression).isZero();
            assertThat(printer.getOutput()).as(expression).contains("code that may change the system properties")
                    .contains("NoDeadlock          n/a");
        }
        for (String[] code : List.of(
                new String[] {
                        "", "",
                        "process(new com.acme.BaseProcessor() {\n    static {\n        System.setProperty(\"a\", \"b\");"
                                + "\n    }\n})" },
                new String[] { "", "", "bean(() -> new com.acme.MyBean(System.setProperty(\"a\", \"b\")))" },
                new String[] { "", "System.getProperties().put(\"a\", \"b\");", "to(\"http:api\")" },
                new String[] { "", "System.clearProperty(\"a\");", "to(\"http:api\")" },
                new String[] { "", "java.lang.System.setProperties(new java.util.Properties());", "to(\"http:api\")" },
                new String[] {
                        "import static java.lang.System.setProperty;\n", "",
                        "process(new com.acme.P(setProperty(\"a\", \"b\")))" },
                new String[] { "import static java.lang.System.*;\n", "", "to(\"http:api\")" })) {
            Path file = Path.of(builder(dir, "", code[1] + "\nfrom(\"file:in\")." + code[2] + ".to(\"http:api\");"));
            Files.writeString(file, code[0] + Files.readString(file));
            assertThat(verify(file.toString())).as(code[0] + code[1] + code[2]).isZero();
            assertThat(printer.getOutput()).as(code[0] + code[1] + code[2])
                    .contains("code that may change the system properties");
        }
        // the properties of the exchange and of the DSL are no system properties, and honest code is no write on System
        for (String step : List.of(
                "setProperty(\"a\", constant(\"b\"))", "setProperty(\"a\").constant(\"b\")",
                "setProperty(\"a\", exchangeProperty(\"b\"))", "process(e -> e.setProperty(\"a\", \"b\"))",
                "process(e -> e.getProperties().put(\"a\", \"b\"))",
                "process(new Processor() {\n    public void process(Exchange exchange) {\n"
                                                                     + "        exchange.getProperties().clear();\n    }\n})",
                "process(e -> System.out.println(System.getProperty(\"a\") + System.currentTimeMillis()))",
                "setBody(constant(\"System.setProperty(a, b) getProperties\"))",
                "process(e -> e.getMessage().setBody(e.getMessage().getBody(jakarta.servlet.http.HttpServletRequest.class)"
                                                                                 + ".getMethod()))",
                "process(e -> e.getMessage().setBody(e.getMessage().getBody(com.google.protobuf.Message.class)"
                                                                                                     + ".getField(null)))",
                "process(e -> e.getMessage().setBody(java.nio.charset.Charset.forName(\"UTF-8\").name()))",
                "process(e -> {\n    if (e.isFailed()) {\n        System.exit(1);\n    }\n})")) {
            assertThat(verify(builder(dir, "", "from(\"file:in\")." + step + ".to(\"http:api\");"))).as(step)
                    .isEqualTo(1);
            assertThat(printer.getOutput()).as(step).doesNotContain("Limits");
        }
        // a lambda value is a limit of its own, not one of the system properties
        verify(builder(dir, "", "from(\"file:in\").setProperty(\"a\", () -> \"b\").to(\"http:api\");"));
        assertThat(printer.getOutput()).doesNotContain("system properties");
    }

    @Test
    void aClassOfTheProjectMadeWhileTheRoutesAreBuiltIsAnAssumption(@TempDir Path dir) throws Exception {
        // its constructor may set nested.timeout as well, which verify does not read
        assertThat(verify(nestedRoute(dir, ".process(new com.acme.Tuner())"), "--bodies=1", "--crashes=0",
                "--failed-calls=0")).isZero();
        assertThat(printer.getOutput()).doesNotContain("Limits").contains("NoDeadlock          ok")
                .contains("com.acme.Tuner: its constructor or static methods may run while the routes");
        // a class of Java or Camel is not named
        assertThat(verify(builder(dir, "", "from(\"file:in\").process(new com.acme.P(java.util.UUID.randomUUID()))"
                                           + ".to(\"http:api\");")))
                .isEqualTo(1);
        assertThat(printer.getOutput()).contains("com.acme.P: its constructor").doesNotContain("UUID:");
        // also when the object is made by a lambda of the file
        for (String[] code : List.of(
                new String[] { "private final Supplier<Processor> s = () -> new com.acme.Tuner();", "process(s.get())" },
                new String[] { "private final Supplier<Object> s = () -> new com.acme.Tuner();", "bean(s)" },
                new String[] {
                        "private final Function<String, Processor> f = n -> new com.acme.Tuner(n);",
                        "process(f.apply(\"a\"))" })) {
            assertThat(verify(builder(dir, code[0], "from(\"file:in\")." + code[1] + ".to(\"http:api\");")))
                    .as(code[1]).isEqualTo(1);
            assertThat(printer.getOutput()).as(code[1]).doesNotContain("Limits")
                    .contains("com.acme.Tuner: its constructor or static methods may run while the routes");
        }
    }

    /** A bean(...) step whose block lambda changes the routes, then makes a bean of the arguments in %s. */
    private static final String CHANGES_BEAN
            = "bean(() -> {\n    getRouteCollection().getRoutes().get(0).errorHandler(deadLetterChannel(\"log:dead\"));\n"
              + "    return new com.acme.MyBean(%s);\n})";

    @Test
    void aBeanOrAClassThatRunsCodeAsItIsMadeStaysALimit(@TempDir Path dir) throws Exception {
        String bad = "private final Supplier<Object> bad = () -> {\n"
                     + "    getRouteCollection().getRoutes().get(0).errorHandler(deadLetterChannel(\"log:dead\"));\n"
                     + "    return new Object();\n};";
        String make = "Object make() {\n    return bad.get();\n}";
        String inner = "class Inner extends com.acme.Base implements Processor {\n    @Override\n    protected void init() {\n"
                       + "        getRouteCollection().getRoutes().get(0).errorHandler(deadLetterChannel(\"log:dead\"));\n"
                       + "    }\n\n    public void process(Exchange e) {\n    }\n}";
        for (String[] code : List.of(
                // bean(Supplier) calls get() while the routes are built
                new String[] { bad, "bean(bad)" },
                new String[] { bad, "bean(this.bad)" },
                // the parser drops a cast and parentheses
                new String[] { bad, "bean((bad))" },
                new String[] { bad, "bean((Supplier<Object>) bad)" },
                new String[] { bad, "bean((Supplier<Object>) () -> bad.get())" },
                new String[] { bad, "bean(bad, \"run\")" },
                new String[] { bad + "\n" + make, "bean(this::make)" },
                new String[] { bad + "\n" + make, "bean(this::make, \"run\")" },
                new String[] {
                        "", "bean(() -> {\n    getRouteCollection().getRoutes().get(0).errorHandler("
                            + "deadLetterChannel(\"log:dead\"));\n    return new Object();\n})" },
                // the parser prints a char without its quotes, and a string without its escapes
                new String[] { "", CHANGES_BEAN.formatted("'A'") },
                new String[] { "", CHANGES_BEAN.formatted("'\\''") },
                new String[] { "", CHANGES_BEAN.formatted("')'") },
                new String[] { "", CHANGES_BEAN.formatted("\"a\" + 'b'") },
                new String[] { "", CHANGES_BEAN.formatted("\"a\\\"b\\n\"") },
                new String[] { "", CHANGES_BEAN.formatted("\"\"\"\n    a)\n    \"\"\"") },
                new String[] { "", CHANGES_BEAN.formatted("10L, 1_000, 0x10, 1.0e3f") },
                new String[] {
                        bad.replace("Supplier<Object> bad = ", "Supplier<Supplier<Object>> ss = () -> "),
                        "bean(ss.get())" },
                new String[] {
                        "private final Supplier<Object> sup = new Supplier<Object>() {\n    public Object get() {\n"
                               + "        return new Object();\n    }\n};",
                        "bean(sup)" },
                // a class whose superclass may call a method it overrides as it is made
                new String[] { inner, "process(new Inner())" },
                new String[] { inner + "\nprivate final Supplier<Processor> s = () -> new Inner();", "process(s.get())" },
                new String[] {
                        "", "process(new com.acme.BaseProcessor() {\n    @Override\n    protected void init() {\n"
                            + "        getRouteCollection().getRoutes().get(0).errorHandler(deadLetterChannel("
                            + "\"log:dead\"));\n    }\n\n    public void process(Exchange e) {\n    }\n})" })) {
            String file = builder(dir, code[0], "from(\"file:in\")." + code[1] + ".to(\"http:api\");");
            assertThat(verify(file)).as(code[0] + code[1]).isZero();
            assertThat(printer.getOutput()).as(code[0] + code[1]).contains("Limits   R.java: ");
        }
        // read: a bean made by new, or by a lambda of the file that makes it, and a class of the file that extends none
        for (String[] code : List.of(
                new String[] { "", "bean(new com.acme.MyBean())" },
                new String[] { "private final Supplier<Object> s = () -> new com.acme.MyBean(\"a\");", "bean(s)" },
                new String[] {
                        "class Inner implements Processor {\n    public void process(Exchange e) {\n    }\n}",
                        "process(new Inner())" })) {
            String file = builder(dir, code[0], "from(\"file:in\")." + code[1] + ".to(\"http:api\");");
            assertThat(verify(file)).as(code[0] + code[1]).isEqualTo(1);
            assertThat(printer.getOutput()).as(code[0] + code[1]).doesNotContain("Limits");
        }
    }

    @Test
    void aMethodOfTheSourceOrOfTheBuilderHidesOneImportedOrOfTheDsl(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        for (String[] code : List.of(
                new String[] { "import static com.acme.Util.getContext;", "new com.acme.P(getContext())", "" },
                new String[] {
                        "import static com.acme.Util.helper;", "new com.acme.P(helper())",
                        "Object helper() {\n    return null;\n}" },
                new String[] { "", "new com.acme.P(header(1))", "Object header(int n) {\n    return null;\n}" })) {
            Files.writeString(file, """
                    %s
                    import org.apache.camel.builder.RouteBuilder;

                    public class R extends RouteBuilder {
                        @Override
                        public void configure() {
                            from("file:in").process(%s).to("http:api");
                        }

                    %s
                    }
                    """.formatted(code[0], code[1], code[2].indent(4)));
            assertThat(verify(file.toString())).as(code[1]).isZero();
            assertThat(printer.getOutput()).as(code[1]).contains("code of the route builder that runs");
        }
    }

    @Test
    void aConstructorAnInitializerOrASuperclassOutsideCamelIsALimit(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        for (String[] code : List.of(
                new String[] { "RouteBuilder", "public R() {\n    errorHandler(deadLetterChannel(\"log:dead\"));\n}" },
                new String[] { "RouteBuilder", "{\n    onException(Exception.class).handled(true);\n}" },
                new String[] { "RouteBuilder", "static {\n    System.setProperty(\"a\", \"b\");\n}" },
                new String[] { "com.acme.MyBase", "" },
                new String[] {
                        "RouteBuilder", "private final String name;\n\npublic R() {\n    super();\n"
                                        + "    this.name = \"r\";\n}" })) {
            Files.writeString(file, """
                    import org.apache.camel.builder.RouteBuilder;

                    public class R extends %s {
                    %s
                        @Override
                        public void configure() {
                            from("file:in").to("http:api");
                        }
                    }
                    """.formatted(code[0], code[1].indent(4)));
            boolean plain = code[1].contains("super()");
            assertThat(verify(file.toString())).as(code[1]).isEqualTo(plain ? 1 : 0);
            if (!plain) {
                assertThat(printer.getOutput()).as(code[1]).contains("Limits   R.java:");
            }
        }
        assertThat(printer.getOutput()).contains(
                "Assumed  http:api keeps a message once the send to it returns (the options that decide this are read");
    }

    @Test
    void aMainClassAddsTheRouteBuilderOfItsPackageOrImport(@TempDir Path dir) throws Exception {
        Path java = Files.createDirectories(dir.resolve("org/acme"));
        Files.writeString(java.resolve("R.java"), """
                package org.acme;

                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @Override
                    public void configure() {
                        from("file:in").to("http:api");
                    }
                }
                """);
        for (String[] main : List.of(
                new String[] { "package org.acme;", "R.class" },
                new String[] { "package org.app;\nimport org.acme.R;", "R.class" },
                new String[] { "package org.app;", "org.acme.R.class" },
                new String[] { "package org.app;\nimport com.other.R;", "R.class" },
                new String[] { "package org.app;\nimport org.acme.*;", "R.class" },
                new String[] { "package org.acme;\nimport com.other.*;", "R.class" },
                new String[] { "package org.app;", "R.class" })) {
            Files.writeString(java.resolve("MyApp.java"), """
                    %s
                    import org.apache.camel.main.Main;

                    public class MyApp {
                        public static void main(String[] args) throws Exception {
                            Main main = new Main();
                            main.configure().addRoutesBuilder(%s);
                            main.run(args);
                        }
                    }
                    """.formatted(main[0], main[1]));
            boolean same
                    = !main[0].contains("com.other.R") && !(main[0].equals("package org.app;") && main[1].equals("R.class"));
            assertThat(verify(dir.toString())).as(main[0] + " " + main[1]).isEqualTo(same ? 1 : 0);
        }
    }

    @Test
    void twoFilesWithTheSameNameAreBothReadAndNamedByTheirPath(@TempDir Path dir) throws Exception {
        route(dir, "from(\"file:in\").to(\"http:api\");");
        // the first has Camel settings, the second none: both are kept, and the first stops the check
        Files.createDirectories(dir.resolve("one"));
        Files.createDirectories(dir.resolve("two"));
        Files.writeString(dir.resolve("one/application.yaml"), "camel:\n  main:\n    name: demo\n");
        Files.writeString(dir.resolve("two/application.yaml"), "server:\n  port: 8080\n");
        assertThat(verify(dir.toString())).isZero();
        assertThat(printer.getOutput()).contains("Limits   one/application.yaml: Camel settings in YAML are not read")
                .doesNotContain("two/application.yaml");

        // a method of the builder in one Routes.java, a static import of the same name in the other
        Path routes = Files.createDirectories(dir.resolve("routes"));
        for (String[] file : List.of(
                new String[] {
                        "a", "", "from(\"file:a\").process(helper()).to(\"http:a\");",
                        "org.apache.camel.Processor helper() {\n    return e -> {\n    };\n}" },
                new String[] {
                        "b", "import static com.acme.Util.helper;",
                        "from(\"file:b\").process(new com.acme.P(helper())).to(\"http:b\");", "" })) {
            Path pkg = Files.createDirectories(routes.resolve(file[0]));
            Files.writeString(pkg.resolve("Routes.java"), """
                    package %s;

                    %s
                    import org.apache.camel.builder.RouteBuilder;

                    public class Routes extends RouteBuilder {
                        @Override
                        public void configure() {
                            %s
                        }

                    %s
                    }
                    """.formatted(file[0], file[1], file[2], file[3].indent(4)));
        }
        assertThat(verify(routes.toString())).isZero();
        assertThat(printer.getOutput()).contains("Limits   a/Routes.java: helper() (line 9): code of the route builder")
                .doesNotContain("b/Routes.java: new com.acme.P(helper())");
        assertThat(printer.getOutput().split("Route    ")).hasSize(3);
    }

    @Test
    void aDirectoryIsReadWithoutBuildOutputTestsHiddenFilesAndLoggingConfiguration(@TempDir Path dir) throws Exception {
        Path java = Files.createDirectories(dir.resolve("src/main/java"));
        route(java, "from(\"file:in\").to(\"http:api\");");
        Path resources = Files.createDirectories(dir.resolve("src/main/resources"));
        Files.writeString(resources.resolve("log4j2.properties"), "logger.camel.name=org.apache.camel\n");
        Files.writeString(resources.resolve("logback.xml"), "<configuration><logger name=\"org.apache.camel\"/>"
                                                            + "</configuration>\n");
        // what the runtime does not run: copies of the build next to a build file, the routes of the tests, tooling
        Files.writeString(dir.resolve("pom.xml"), "<project/>\n");
        Files.createDirectories(dir.resolve("module"));
        Files.writeString(dir.resolve("module/pom.xml"), "<project/>\n");
        for (String other : List.of("target/classes/R.java", "build/R.java", "out/production/R.java",
                "module/target/classes/R.java", "src/test/java/TestRoute.java", ".camel-jbang/R.java")) {
            Path file = dir.resolve(other);
            Files.createDirectories(file.getParent());
            Files.writeString(file, Files.readString(java.resolve("R.java")).replace("file:in", "file:other"));
        }
        Files.writeString(dir.resolve("target/classes/application.properties"), "camel.main.tracing=true\n");
        Files.writeString(dir.resolve("src/test/application.yaml"), "camel:\n  main:\n    name: test\n");
        // in the sources, the same names are packages, and an XML file named like a logging one may hold routes
        for (String pkg : List.of("out", "build", "bin", "target")) {
            Path file = Files.createDirectories(java.resolve("com/acme/" + pkg)).resolve("R.java");
            Files.writeString(file, Files.readString(java.resolve("R.java")).replace("file:in", "file:" + pkg));
        }
        Files.writeString(resources.resolve("logback-routes.xml"), """
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route>
                        <from uri="file:xml"/>
                        <to uri="http:api"/>
                    </route>
                </routes>
                """);
        assertThat(verify(dir.toString())).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits").doesNotContain("file:other")
                .contains("file:out ->", "file:build ->", "file:bin ->", "file:target ->", "file:xml ->");
        // a logging configuration given with --properties is not one of Camel, and the output says so
        assertThat(verify(dir.toString(), "--properties=" + resources.resolve("log4j2.properties"))).isEqualTo(1);
        assertThat(printer.getOutput()).doesNotContain("Limits").contains("Not read: ")
                .contains("log4j2.properties: the configuration of a logging framework, which --properties does not read");

        // a folder without a build (a JBang folder): out, bin, build and target are read, as nothing says they are output
        Path flat = Files.createDirectories(dir.resolve("flat"));
        route(flat, "from(\"file:in\").to(\"http:api\");");
        for (String output : List.of("out", "bin", "build", "target")) {
            Path file = Files.createDirectories(flat.resolve(output)).resolve("R.java");
            Files.writeString(file, Files.readString(flat.resolve("R.java")).replace("file:in", "file:" + output));
        }
        assertThat(verify(flat.toString())).isEqualTo(1);
        assertThat(printer.getOutput()).contains("file:out ->", "file:bin ->", "file:build ->", "file:target ->");
    }

    @Test
    void twoFilesKeepDifferentNamesWhateverTheArgumentsGiven() {
        // a directory c gives a/R.java; the files a/R.java and b/R.java given as files are both R.java, then the path
        // as given, which is the name of the first: then each by its path from the working directory
        Path cwd = Path.of("").toAbsolutePath();
        Map<Path, String[]> found = new LinkedHashMap<>();
        found.put(cwd.resolve("x/c/a/R.java"), new String[] { "a/R.java", "x/c/a/R.java" });
        found.put(cwd.resolve("a/R.java"), new String[] { "R.java", "a/R.java" });
        found.put(cwd.resolve("b/R.java"), new String[] { "R.java", "b/R.java" });
        assertThat(VerifyCommand.named(found)).extracting(VerifyCommand.Input::name)
                .containsExactly("x/c/a/R.java", "a/R.java", "b/R.java");
    }

    @Test
    void theOptionsAreCheckedBeforeTheFiles(@TempDir Path dir) {
        assertThatThrownBy(() -> verify(dir.toString(), "--messages=0")).isInstanceOf(CliException.class)
                .hasMessageContaining("--messages must be from 1 to 26")
                .extracting(e -> ((CliException) e).getExitCode()).isEqualTo(2);
        assertThatThrownBy(() -> verify(DIR + "JpaIdempotentRoute.java", "--messages=2", "--bodies=A,B"))
                .isInstanceOf(CliException.class).hasMessageContaining("--bodies and --messages cannot be used together")
                .extracting(e -> ((CliException) e).getExitCode()).isEqualTo(2);
    }

    /** The output with the lines that the report wraps joined again, so a long line reads as one. */
    private String unwrapped() {
        return printer.getOutput().replace("\n         ", " ");
    }

    /**
     * The types of bean that Camel takes from the registry for every route, as {@code RegistryBeans} of the verify
     * module lists them, by their full name as a source writes it.
     */
    /** Runs verify, and checks its exit code, with the output as the description. */
    private void assertExit(int expected, String... args) throws Exception {
        int code = verify(args);
        assertThat(code).as(printer.getOutput()).isEqualTo(expected);
    }

    static List<String> registryTypes() {
        return List.of(
                "org.apache.camel.spi.InterceptStrategy", "org.apache.camel.spi.RoutePolicyFactory",
                "org.apache.camel.spi.ProcessorFactory", "org.apache.camel.spi.EndpointStrategy",
                "org.apache.camel.model.ModelLifecycleStrategy", "org.apache.camel.builder.RouteBuilderLifecycleStrategy",
                "org.apache.camel.spi.LifecycleStrategy", "org.apache.camel.spi.ComponentCustomizer",
                "org.apache.camel.spi.UnitOfWorkFactory", "org.apache.camel.spi.ExchangeFactory",
                "org.apache.camel.spi.EventNotifier", "org.apache.camel.spi.ManagementStrategy",
                "org.apache.camel.spi.LogListener", "org.apache.camel.spi.CamelContextCustomizer",
                "org.apache.camel.CamelConfiguration", "org.apache.camel.spi.OnCamelContextInitializing",
                "org.apache.camel.spi.OnCamelContextInitialized", "org.apache.camel.spi.OnCamelContextStarting",
                "org.apache.camel.spi.OnCamelContextStarted", "org.apache.camel.spi.OnCamelContextStopping",
                "org.apache.camel.spi.OnCamelContextStopped", "org.apache.camel.main.MainListener",
                "org.apache.camel.spi.RouteController", "org.apache.camel.spi.ShutdownStrategy",
                "org.apache.camel.spi.InflightRepository", "org.apache.camel.spi.AsyncProcessorAwaitManager",
                "org.apache.camel.spi.ExecutorServiceManager", "org.apache.camel.spi.ThreadPoolFactory",
                "org.apache.camel.spi.ExecutorServiceManager.ThreadFactoryListener", "org.apache.camel.spi.ReactiveExecutor",
                "org.apache.camel.processor.errorhandler.ExceptionPolicyStrategy", "org.apache.camel.spi.PropertiesComponent",
                "org.apache.camel.spi.PropertiesSource", "org.apache.camel.spi.ClassResolver",
                "org.apache.camel.spi.FactoryFinderResolver", "org.apache.camel.spi.Debugger", "org.apache.camel.RoutesBuilder",
                "org.apache.camel.builder.RouteBuilder", "org.apache.camel.builder.LambdaRouteBuilder",
                "org.apache.camel.RouteConfigurationsBuilder", "org.apache.camel.builder.RouteConfigurationBuilder");
    }

    private static String simple(String type) {
        return type.substring(type.lastIndexOf('.') + 1);
    }

    /** A route file whose class has these members, with a route that loses no message but sends twice. */
    private static String withMembers(String members, String imports) {
        return """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.builder.RouteBuilder;
                %s
                public class R extends RouteBuilder {

                %s

                    @Override
                    public void configure() {
                        from("file:in").to("http:api");
                    }
                }
                """.formatted(imports, members.indent(4));
    }

    @Test
    void theTypesTestedAreThoseOfTheList() {
        assertThat(RegistryBeans.types())
                .containsExactlyElementsOf(registryTypes().stream().map(VerifyCommandTest::simple).toList());
    }

    @ParameterizedTest
    @MethodSource("registryTypes")
    void aBeanThatCamelTakesFromTheRegistryForEveryRouteIsALimit(String type, @TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        Files.writeString(file, withMembers("@BindToRegistry\npublic %s hook() {\n    return null;\n}".formatted(type), ""));

        assertExit(0, file.toString());
        String name = simple(type);
        assertThat(unwrapped()).contains(
                "Limits   R.java: bean hook, from its @BindToRegistry method, is " + ("AEIOU".indexOf(name.charAt(0)) >= 0
                        ? "an " : "a ") + name + ", which Camel takes from the registry by its type and applies to every"
                                         + " route: it ");
    }

    @Test
    void aBeanIsReadByTheTypeItIsDeclaredWithAndByItsClass(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        String imports = """
                import org.apache.camel.CamelContext;
                import org.apache.camel.NamedNode;
                import org.apache.camel.Processor;
                import org.apache.camel.spi.InterceptStrategy;
                """;
        for (String bean : List.of(
                // a lambda: the type of the method
                "@BindToRegistry\npublic InterceptStrategy audit() {\n    return (context, definition, target, next) -> target;\n}",
                // a class the model does not know, by the type of the method
                "@BindToRegistry\npublic InterceptStrategy audit() {\n    return new com.acme.Audit();\n}",
                // a field of an anonymous class
                "@BindToRegistry\nprivate final InterceptStrategy audit = new InterceptStrategy() {\n"
                                                                                                            + "    public Processor wrapProcessorInInterceptors(\n            CamelContext c, NamedNode d, Processor t,"
                                                                                                            + " Processor n) {\n        return t;\n    }\n};",
                // the beans of Spring and CDI
                "@org.springframework.context.annotation.Bean\npublic InterceptStrategy audit() {\n    return null;\n}",
                "@jakarta.enterprise.inject.Produces\n@jakarta.inject.Named\npublic InterceptStrategy audit() {\n"
                                                                                                                         + "    return null;\n}",
                // an interface of the route file
                "@BindToRegistry\npublic MyHook audit() {\n    return (context, definition, target, next) -> target;\n}\n\n"
                                                                                                                                                  + "interface MyHook extends InterceptStrategy {\n}")) {
            Files.writeString(file, withMembers(bean, imports));
            assertExit(0, file.toString());
            assertThat(unwrapped()).as(bean).contains("Limits   R.java: bean audit, from its @")
                    .contains(", is an InterceptStrategy")
                    .contains(", which Camel takes from the registry by its type and applies to every route: it wraps"
                              + " every step of every route, and can skip, repeat or replace it, so a message can be"
                              + " dropped, redirected or sent twice")
                    .doesNotContain("cannot read");
        }

        // a class of the route file, bound by a method that returns an Object
        Files.writeString(file,
                withMembers(
                        """
                                @BindToRegistry
                                public Object policies() {
                                    return new Policies();
                                }

                                public static class Policies implements RoutePolicyFactory {
                                    public RoutePolicy createRoutePolicy(org.apache.camel.CamelContext c, String id, org.apache.camel.NamedNode r) {
                                        return null;
                                    }
                                }
                                """,
                        "import org.apache.camel.spi.RoutePolicy;\nimport org.apache.camel.spi.RoutePolicyFactory;\n"));
        assertExit(0, file.toString());
        assertThat(unwrapped()).contains(
                "Limits   R.java: bean policies, from its @BindToRegistry method, is a RoutePolicyFactory (Policies), which"
                                         + " Camel takes from the registry by its type and applies to every route: it gives every route a"
                                         + " route policy, which can stop or suspend the route",
                "R.java: Policies, when it is a bean, is a RoutePolicyFactory, which Camel takes");
    }

    @Test
    void aBeanWhoseClassVerifyCannotTellIsALimitUnlessAStepNamesIt(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        String hook = "import com.acme.Hook;\nimport org.apache.camel.Processor;\n";
        String cannot = "Limits   R.java: bean audit, from its @BindToRegistry method, is of a class that verify cannot"
                        + " read (Hook), and no step names it: Camel takes some beans of the registry by their type and"
                        + " applies them to every route, such as an InterceptStrategy, an EventNotifier or a LogListener,"
                        + " which can stop, skip, repeat or redirect a message";
        String noClass = "Limits   R.java: bean audit, from its @BindToRegistry method, gives no class that verify can"
                         + " read (the source does not show it), and no step names it: Camel takes some beans";
        for (List<String> probe : List.of(
                // a class of the project, declared with a type of Camel or of the JDK, which any bean may have
                List.of("public Processor audit() {\n    return new Hook();\n}", cannot),
                List.of("public org.apache.camel.Processor audit() {\n    return new Hook();\n}", cannot),
                List.of("public Runnable audit() {\n    return new Hook();\n}", cannot),
                List.of("public org.apache.camel.spi.ThreadPoolProfile audit() {\n    return new Hook();\n}", cannot),
                List.of("public Processor audit() {\n    Processor p = new Hook();\n    return p;\n}", cannot),
                // the class is not shown
                List.of("public Processor audit() {\n    return Hook.create();\n}", noClass),
                List.of("public Object audit() {\n    return exchange -> { };\n}", noClass))) {
            Files.writeString(file, withMembers("@BindToRegistry\n" + probe.get(0), hook));
            assertExit(0, file.toString());
            assertThat(unwrapped()).as(probe.get(0)).contains(probe.get(1));
        }

        // a LogListener is called with the exchange of every log step, and can stop the route
        for (String listener : List.of(
                "public LogListener stopper() {\n    return (e, l, m) -> {\n        e.setRouteStop(true);\n"
                                       + "        return m;\n    };\n}",
                "public org.apache.camel.spi.LogListener stopper() {\n    return null;\n}")) {
            Files.writeString(file, withMembers("@BindToRegistry\n" + listener, "import org.apache.camel.spi.LogListener;\n"));
            assertExit(0, file.toString());
            assertThat(unwrapped()).as(listener).contains(
                    "Limits   R.java: bean stopper, from its @BindToRegistry method, is a LogListener, which Camel takes"
                                                          + " from the registry by its type and applies to every route: it is called with the exchange of"
                                                          + " every log step, and can change it or stop the route");
        }

        // a step that names it takes it as what the step uses, and the Assumed line says so
        Files.writeString(file, withMembers("@BindToRegistry\npublic Processor audit() {\n    return new Hook();\n}", hook)
                .replace(".to(\"http:api\")", ".process(\"audit\").to(\"http:api\")"));
        assertExit(1, file.toString());
        assertThat(unwrapped()).doesNotContain("Limits").contains(
                "Assumed  R.java: bean audit, from its @BindToRegistry method, is of a class that verify cannot read"
                                                                  + " (Hook), and is taken to act on messages only at the steps that name it, not on every"
                                                                  + " route, as an InterceptStrategy or an EventNotifier would");
    }

    @Test
    void aClassOfTheRouteFileThatCamelTakesFromTheRegistryIsALimit(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        // a base class of Camel whose name is not the type, by the real types of Camel
        Files.writeString(file, withMembers("""
                @BindToRegistry
                public Object audit() {
                    return new Audit();
                }

                public static class Audit extends ModelLifecycleStrategySupport {
                }
                """, "import org.apache.camel.model.ModelLifecycleStrategySupport;\n"));
        assertExit(0, file.toString());
        assertThat(unwrapped()).contains(
                "Limits   R.java: bean audit, from its @BindToRegistry method, is a ModelLifecycleStrategy (Audit), which"
                                         + " Camel takes from the registry by its type and applies to every route: it can change any"
                                         + " route before it is built",
                "R.java: Audit, when it is a bean, is a ModelLifecycleStrategy, which Camel takes");

        // a class that a runtime binds by its annotation, with no bean method
        Files.writeString(file, withMembers("""
                @BindToRegistry
                public static class Audit implements CamelConfiguration {
                }
                """, "import org.apache.camel.CamelConfiguration;\n"));
        assertExit(0, file.toString());
        assertThat(unwrapped()).contains(
                "Limits   R.java: Audit, when it is a bean, is a CamelConfiguration, which Camel takes from the registry by"
                                         + " its type and applies to every route: it runs code with the CamelContext at startup, which can"
                                         + " change the routes");
    }

    @Test
    void aBeanOfTheXmlDslOrAClassOfTheFilesThatCamelTakesFromTheRegistryIsALimit(@TempDir Path dir) throws Exception {
        // camel run binds the beans of an XML DSL file before Camel Main looks these types up, so it applies them
        Path xml = dir.resolve("r.xml");
        String routes = """
                <camel>
                    %s
                    <route>
                        <from uri="file:in"/>
                        <to uri="http:api"/>
                    </route>
                </camel>
                """;
        String made = "Limits   r.xml: bean audit, from its bean element, gives no class that verify can read (it is made"
                      + " by its %s), and no step names it: Camel takes some beans";
        for (List<String> probe : List.of(
                List.of("<bean name=\"audit\" type=\"com.acme.AuditInterceptStrategy\"/>",
                        "Limits   r.xml: bean audit, from its bean element, is an InterceptStrategy (AuditInterceptStrategy),"
                                                                                           + " which Camel takes from the registry by its type and applies to every route"),
                // a class of Camel that is an EndpointStrategy, whatever its name: it can skip the send
                List.of("<bean name=\"audit\" type=\"org.apache.camel.processor.InterceptSendToEndpointCallback\"/>",
                        "Limits   r.xml: bean audit, from its bean element, is an EndpointStrategy"
                                                                                                                      + " (InterceptSendToEndpointCallback), which Camel takes from the registry by its type and"
                                                                                                                      + " applies to every route: it can replace any endpoint that the routes use, so a send can be"
                                                                                                                      + " skipped or redirected"),
                List.of("<bean name=\"audit\" type=\"com.acme.AuditConfiguration\"/>",
                        "Limits   r.xml: bean audit, from its bean element, is of a class that verify cannot read"
                                                                                       + " (AuditConfiguration), and no step names it"),
                List.of("<bean name=\"audit\" type=\"com.acme.StopLogListener\"/>",
                        "Limits   r.xml: bean audit, from its bean element, is a LogListener (StopLogListener)"),
                // a bean made by a builder, a factory or a script may be of any class, whatever its type says
                List.of("<bean name=\"audit\" type=\"org.apache.camel.Processor\" builderClass=\"com.acme.HookBuilder\"/>",
                        made.formatted("builderClass")),
                List.of("<bean name=\"audit\" type=\"java.lang.Runnable\" scriptLanguage=\"groovy\">"
                        + "<script>new com.acme.Hook()</script></bean>",
                        made.formatted("script")),
                List.of("<bean name=\"f\" type=\"java.lang.Object\"/>"
                        + "<bean name=\"audit\" type=\"org.apache.camel.Processor\" factoryBean=\"f\" factoryMethod=\"hook\"/>",
                        made.formatted("factoryBean")),
                List.of("<bean name=\"audit\" type=\"java.util.Objects\" factoryMethod=\"requireNonNull\"/>",
                        made.formatted("factoryMethod")))) {
            Files.writeString(xml, routes.formatted(probe.get(0)));
            assertExit(0, xml.toString());
            assertThat(unwrapped()).as(probe.get(0)).contains(probe.get(1));
        }

        // its source, in the files given, says what it is
        Files.writeString(xml, routes.formatted("<bean name=\"audit\" type=\"com.acme.Audit\"/>"));
        Files.writeString(dir.resolve("Audit.java"), """
                package com.acme;

                import org.apache.camel.spi.CamelEvent;
                import org.apache.camel.support.EventNotifierSupport;

                public class Audit extends EventNotifierSupport {
                    @Override
                    public void notify(CamelEvent event) {
                    }
                }
                """);
        assertExit(0, dir.toString());
        assertThat(unwrapped()).contains(
                "Limits   Audit.java: a Java class that is not a route builder: Audit, when it is a bean, is an"
                                         + " EventNotifier, which Camel takes from the registry by its type and applies to every route: it is"
                                         + " called with every exchange and route event, and can change the exchange or stop the route");
    }

    @Test
    void aBeanKnownNotToActOnMessagesLeavesTheRoutesChecked(@TempDir Path dir) throws Exception {
        // Camel applies a RoutePolicy only to a route that names it; the others are known classes or plain objects
        Path file = dir.resolve("R.java");
        Files.writeString(file, withMembers("""
                @BindToRegistry
                public RoutePolicy policy() {
                    return new ThrottlingInflightRoutePolicy();
                }

                @BindToRegistry
                public Object keys() {
                    return new MemoryIdempotentRepository();
                }

                @BindToRegistry
                public String greeting() {
                    return "hello";
                }

                @BindToRegistry
                public Object holder() {
                    return new Holder();
                }

                @BindToRegistry
                public java.util.concurrent.atomic.AtomicInteger counter() {
                    return new java.util.concurrent.atomic.AtomicInteger();
                }

                public static class Holder {
                    String value;
                }
                """, """
                import org.apache.camel.spi.RoutePolicy;
                import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
                import org.apache.camel.throttling.ThrottlingInflightRoutePolicy;
                """));
        assertExit(1, file.toString());
        assertThat(unwrapped()).doesNotContain("Limits").doesNotContain("cannot read");

        // a data source of a library that verify cannot read is taken as one, and the Assumed line says so
        Files.writeString(file, withMembers("""
                @BindToRegistry
                public DataSource ds() {
                    BasicDataSource ds = new BasicDataSource();
                    ds.setUrl("jdbc:h2:mem:test");
                    return ds;
                }
                """, "import javax.sql.DataSource;\nimport org.apache.commons.dbcp2.BasicDataSource;\n"));
        assertExit(1, file.toString());
        assertThat(unwrapped()).doesNotContain("Limits").contains(
                "Assumed  R.java: bean ds, from its @BindToRegistry method, is of a class that verify cannot read"
                                                                  + " (BasicDataSource), and is taken to be only a DataSource, which acts on no message");
    }

    @Test
    void aBeanWhoseCodeCanGetTheCamelContextOrTakeTheMessagesIsALimit(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        String reaches = ": with the CamelContext, code can add an InterceptStrategy, an EventNotifier or a route as Camel"
                         + " binds or starts the bean, which can stop, skip, repeat or redirect a message";
        String audit = """
                public static class Audit %s {
                    %s
                    CamelContext context;

                    public CamelContext getCamelContext() {
                        return context;
                    }

                    public void %s(CamelContext context) {
                        this.context = context;
                        context.getCamelContextExtension().addInterceptStrategy((c, d, target, next) -> e -> { });
                    }
                }
                """;
        String imports = "import org.apache.camel.BeanInject;\nimport org.apache.camel.CamelContext;\n"
                         + "import org.apache.camel.CamelContextAware;\n";
        for (List<String> probe : List.of(
                // Camel gives a CamelContextAware bean the CamelContext as it binds it
                List.of("@BindToRegistry\npublic Audit audit() {\n    return new Audit();\n}\n\n"
                        + audit.formatted("implements CamelContextAware", "", "setCamelContext"),
                        "Limits   R.java: bean audit, from its @BindToRegistry method, is of Audit, a class of the files"
                                                                                                  + " given whose code can get the CamelContext (CamelContext)"
                                                                                                  + reaches),
                // an init method, with the CamelContext that Camel injects
                List.of("@BindToRegistry(initMethod = \"init\")\npublic Audit audit() {\n    return new Audit();\n}\n\n"
                        + audit.formatted("", "@BeanInject", "init"),
                        "Limits   R.java: bean audit, from its @BindToRegistry method, is of Audit, a class of the files"
                                                                      + " given whose code can get the CamelContext"),
                List.of("@BindToRegistry(initMethod = \"init\", beanPostProcess = true)\npublic Audit audit() {\n"
                        + "    return new Audit();\n}\n\n" + audit.formatted("", "@BeanInject", "init"),
                        "Limits   R.java: bean audit, from its @BindToRegistry method, is of Audit, a class of the files"
                                                                                                         + " given whose code can get the CamelContext"),
                // an init method of a class that verify cannot read
                List.of("@BindToRegistry(initMethod = \"init\")\npublic Object audit() {\n    return new com.acme.Audit();\n}",
                        "Limits   R.java: bean audit, from its @BindToRegistry method, has an initMethod (init) that Camel runs"
                                                                                                                                + " as it binds it, and is of a class that verify cannot read (Audit)"
                                                                                                                                + reaches),
                // the method that makes the bean gets the CamelContext
                List.of("@BindToRegistry\npublic Object audit(CamelContext context) {\n    return new String();\n}",
                        "Limits   R.java: bean audit, from its @BindToRegistry method, is made by code that gets the"
                                                                                                                     + " CamelContext (CamelContext)"
                                                                                                                     + reaches),
                // a class with @BindToRegistry that a runtime binds, with no bean method
                List.of("@BindToRegistry\n" + audit.formatted("implements CamelContextAware", "", "setCamelContext"),
                        "Limits   R.java: Audit, which Camel binds as a bean by its @BindToRegistry, is of Audit, a class of"
                                                                                                                      + " the files given whose code can get the CamelContext (CamelContext)"
                                                                                                                      + reaches))) {
            Files.writeString(file, withMembers(probe.get(0), imports));
            assertExit(0, file.toString());
            assertThat(unwrapped()).as(probe.get(0)).contains(probe.get(1));
        }

        // a @Consume method takes the files of the route, on the route builder or on a bean that Camel post-processes
        String consume = "Limits   R.java: %s has a @Consume member, which Camel makes a consumer or a producer of an"
                         + " endpoint of its own when the class is a route builder or a bean that Camel post-processes, so"
                         + " the messages of a route can be taken or sent where verify does not see";
        for (List<String> probe : List.of(
                List.of("@Consume(\"file:in\")\npublic void take(String body) {\n}", "R"),
                List.of("@BindToRegistry(beanPostProcess = true)\npublic Taker taker() {\n    return new Taker();\n}\n\n"
                        + "public static class Taker {\n    @Consume(\"file:in\")\n    public void take(String body) {\n"
                        + "    }\n}",
                        "Taker"))) {
            Files.writeString(file, withMembers(probe.get(0), "import org.apache.camel.Consume;\n"));
            assertExit(0, file.toString());
            assertThat(unwrapped()).as(probe.get(0)).contains(consume.formatted(probe.get(1)));
        }

        // a class of another route file, in another package, is not the class that an import on demand gives
        Files.writeString(file, withMembers("@BindToRegistry\npublic Object audit() {\n    return new Audit();\n}",
                "import com.acme.*;\n"));
        Files.writeString(dir.resolve("R2.java"), """
                package other;

                import org.apache.camel.builder.RouteBuilder;

                public class R2 extends RouteBuilder {
                    public static class Audit {
                    }

                    @Override
                    public void configure() {
                        from("file:in2").to("http:api2");
                    }
                }
                """);
        assertExit(0, dir.toString());
        assertThat(unwrapped()).contains(
                "Limits   R.java: bean audit, from its @BindToRegistry method, is of a class that verify cannot read"
                                         + " (Audit), and no step names it");
    }

    @Test
    void aBeanOfCamelThatTakesNoMessageADataSourceOrAnInitMethodOfTheJdkLeavesTheRoutesChecked(@TempDir Path dir)
            throws Exception {
        Path xml = dir.resolve("r.xml");
        String routes = """
                <camel>
                    %s
                    <route>
                        <from uri="file:in"/>
                        <to uri="http:api"/>
                    </route>
                </camel>
                """;
        Files.writeString(xml, routes.formatted("""
                <bean name="repo" type="org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository"/>
                <bean name="strat" type="org.apache.camel.processor.aggregate.UseLatestAggregationStrategy"/>
                <bean name="hfs" type="org.apache.camel.support.DefaultHeaderFilterStrategy"/>
                <bean name="ds" type="org.apache.commons.dbcp2.BasicDataSource"/>
                <bean name="ssl" type="org.apache.camel.support.jsse.SSLContextParameters"/>
                <bean name="pol" type="org.apache.camel.throttling.ThrottlingInflightRoutePolicy"/>
                <bean name="noop" type="org.apache.camel.processor.StopProcessor"/>
                <bean name="counter" type="java.util.concurrent.atomic.AtomicLong" initMethod="incrementAndGet"/>
                """));
        assertExit(1, xml.toString());
        assertThat(unwrapped()).doesNotContain("Limits").contains(
                "Assumed  r.xml: bean ds, from its bean element, is of a class that verify cannot read (BasicDataSource),"
                                                                  + " and is taken to be only a DataSource, which acts on no message, not on every route, as an"
                                                                  + " InterceptStrategy or an EventNotifier would, and to leave the CamelContext alone");

        // a class of the route file that extends a route policy of Camel, and whose code cannot get the CamelContext
        Path file = dir.resolve("R.java");
        Files.delete(xml);
        Files.writeString(file, withMembers("""
                @BindToRegistry
                public Pol pol() {
                    return new Pol();
                }

                public static class Pol extends RoutePolicySupport {
                }
                """, "import org.apache.camel.support.RoutePolicySupport;\n"));
        assertExit(1, file.toString());
        assertThat(unwrapped()).doesNotContain("Limits").doesNotContain("bean pol");
    }

    @Test
    void aBeanOfAFileWhoseCodeGetsTheCamelContextIsALimit(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        String route = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.builder.RouteBuilder;

                class Audit {
                    private long n;

                    Audit() {
                    }

                    Audit(long n) {
                        this.n = n;
                    }

                    public void setN(long n) {
                        this.n = n;
                    }
                }

                class Hooks {
                    static long add(RouteBuilder b) {
                        b.getContext().getCamelContextExtension().addInterceptStrategy((c, d, target, next) -> e -> { });
                        return 0;
                    }
                }

                public class R extends RouteBuilder {
                    @BindToRegistry
                    public Audit audit() {
                        %s
                    }

                    private long delay() {
                        getContext().setDelayer(60000L);
                        return 0;
                    }

                    private long hook() {
                        getContext().getCamelContextExtension().addInterceptStrategy((c, d, target, next) -> e -> { });
                        return 0;
                    }

                    @Override
                    public void configure() {
                        from("file:in").to("http:api");
                    }
                }
                """;
        String limit = "Limits   R.java: bean audit, from its @BindToRegistry method, is declared in a file whose code gets"
                       + " the CamelContext (getContext), and verify does not follow the calls of the code that makes the"
                       + " bean: with the CamelContext, code can add an InterceptStrategy";
        for (String body : List.of(
                // a helper method of the route builder that turns on the delayer, or adds an InterceptStrategy
                "return new Audit(delay());",
                "return new Audit(hook());",
                // a class of the file
                "return new Audit(Hooks.add(this));",
                // a setter given what a helper returns
                "Audit a = new Audit();\na.setN(hook());\nreturn a;",
                // the bean alone, in the same file
                "return new Audit();")) {
            Files.writeString(file, route.formatted(body));
            assertExit(0, file.toString());
            assertThat(unwrapped()).as(body).contains(limit);
        }

        // the same bean, in a file with no code that gets the CamelContext
        Files.writeString(file, route.formatted("return new Audit(1L);")
                .replaceAll("(?s)class Hooks \\{.*?\n}\n", "")
                .replaceAll("(?s)    private long delay\\(\\).*?return 0;\n    }\n\n    private long hook\\(\\).*?return 0;\n"
                            + "    }\n",
                        ""));
        assertExit(1, file.toString());
        assertThat(unwrapped()).doesNotContain("Limits");
    }

    @Test
    void aBeanMadeByAMethodWithParametersOrInAFileThatMakesAConsumerIsALimit(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        String route = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.builder.RouteBuilder;

                class Audit {
                    Audit(long ignored) {
                    }
                }

                public class R extends RouteBuilder {
                    @BindToRegistry
                    public Audit audit(%s) throws Exception {
                        return new Audit(hook(%s));
                    }

                    private long hook(%s) throws Exception {
                        %s
                        return 0;
                    }

                    @Override
                    public void configure() throws Exception {
                        from("file:in").to("http:api");
                    }
                }
                """;
        // Camel gives the CamelContext to a parameter of type Object, which then turns on the delayer
        Files.writeString(file, route.formatted("Object o", "o", "Object o",
                "o.getClass().getMethod(\"setDelayer\", Long.class).invoke(o, 60000L);"));
        assertExit(0, file.toString());
        assertThat(unwrapped()).contains(
                "Limits   R.java: bean audit, from its @BindToRegistry method, is made by a method whose parameter"
                                         + " (Object o) Camel can fill with the CamelContext, its registry or its type converter:"
                                         + " with the CamelContext, code can add an InterceptStrategy");
        // a parameter of a supertype of the CamelContext, read from the class path
        Files.writeString(file, route.formatted("AutoCloseable c", "0", "long l", ""));
        assertExit(0, file.toString());
        assertThat(unwrapped()).contains("is made by a method whose parameter (AutoCloseable c)");
        // a consumer of the endpoint of the route, made by a helper of the route builder, takes its files
        Files.writeString(file, route.formatted("", "", "", "endpoint(\"file:in\").createConsumer(e -> { }).start();"));
        assertExit(0, file.toString());
        assertThat(unwrapped()).contains(
                "Limits   R.java: bean audit, from its @BindToRegistry method, is declared in a file whose code gets"
                                         + " the CamelContext (endpoint), and verify does not follow the calls of the code that makes"
                                         + " the bean");
        // the control: no parameter, and a helper that touches no endpoint
        Files.writeString(file, route.formatted("java.util.List<String> names", "names.size()", "int n",
                "System.out.println(\"audit\");"));
        assertExit(1, file.toString());
        assertThat(unwrapped()).doesNotContain("Limits");
    }

    @Test
    void aBeanOfABuilderWithAnInjectedFieldOrAGenericParameterIsALimit(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("R.java");
        String route = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.builder.RouteBuilder;
                %s

                class Audit {
                    Audit(long ignored) {
                    }
                }

                public class R extends RouteBuilder {
                    %s

                    @BindToRegistry
                    public %s Audit audit(%s) throws Exception {
                        return new Audit(hook(%s));
                    }

                    private long hook(Object o) throws Exception {
                        %s
                        return 0;
                    }

                    @Override
                    public void configure() throws Exception {
                        from("file:in").to("http:api");
                    }
                }
                """;
        // Camel injects the CamelContext into the field, and the model it has then skips every route
        Files.writeString(file, route.formatted("import org.apache.camel.model.Model;",
                "@jakarta.inject.Inject\n    Model model;", "", "", "null",
                "model.setRouteFilterPattern(\"nothing\", null);"));
        assertExit(0, file.toString());
        assertThat(unwrapped()).contains(
                "Limits   R.java: bean audit, from its @BindToRegistry method, is declared in a file whose code gets"
                                         + " the CamelContext (");
        // the same with @Autowired on a field of type Object
        Files.writeString(file, route.formatted("",
                "@org.springframework.beans.factory.annotation.Autowired\n    Object ctx;", "", "", "ctx",
                "o.getClass().getMethod(\"setDelayer\", Long.class).invoke(o, 60000L);"));
        assertExit(0, file.toString());
        assertThat(unwrapped()).contains("is declared in a file whose code gets the CamelContext (@org.springframework");
        // a type variable of the method, whatever its name, is an Object, which Camel fills with the CamelContext
        Files.writeString(file, route.formatted("", "", "<Ctx>", "Ctx o", "o",
                "o.getClass().getMethod(\"setDelayer\", Long.class).invoke(o, 60000L);"));
        assertExit(0, file.toString());
        assertThat(unwrapped()).contains(
                "Limits   R.java: bean audit, from its @BindToRegistry method, is made by a method whose parameter"
                                         + " (Ctx o) Camel can fill with the CamelContext");
        // the control: a field of the builder that is not injected, and a method that is not generic
        Files.writeString(file, route.formatted("", "java.util.List<String> names = new java.util.ArrayList<>();", "",
                "", "names", "System.out.println(o);"));
        assertExit(1, file.toString());
        assertThat(unwrapped()).doesNotContain("Limits");
    }

    @Test
    void aBeanOfAClassOfAnotherJavaFileGivenIsJudgedByItsCode(@TempDir Path dir) throws Exception {
        Path route = dir.resolve("R.java");
        Files.writeString(route, """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @BindToRegistry
                    public MyBean myBean() {
                        return new MyBean();
                    }

                    @Override
                    public void configure() throws Exception {
                        from("file:in").to("http:api");
                    }
                }
                """);
        // alone, the class of the bean is one that verify cannot read
        assertExit(0, route.toString());
        assertThat(unwrapped()).contains(
                "Limits   R.java: bean myBean, from its @BindToRegistry method, is of a class that verify cannot read"
                                         + " (MyBean)");
        // given next to the route, a plain class leaves the route checked
        Path bean = dir.resolve("MyBean.java");
        Files.writeString(bean, """
                public class MyBean {
                    public String hello(String name) {
                        return "Hello " + name;
                    }
                }
                """);
        assertExit(1, dir.toString());
        assertThat(unwrapped()).doesNotContain("Limits");
        assertExit(1, route.toString(), bean.toString());
        assertThat(unwrapped()).doesNotContain("Limits");
        // a file whose code gets the CamelContext through an injected field is a limit, as for a route file
        Files.writeString(bean, """
                public class MyBean {
                    @jakarta.inject.Inject
                    Object context;

                    public String hello(String name) {
                        return "Hello " + name;
                    }
                }
                """);
        assertExit(0, dir.toString());
        assertThat(unwrapped()).contains(
                "Limits   MyBean.java: a Java class that is not a route builder, whose code gets the CamelContext"
                                         + " (@jakarta.inject.Inject Object context)");
    }

    @Test
    void aClassThatARuntimeBindsByAnAnnotationIsABean(@TempDir Path dir) throws Exception {
        Path route = dir.resolve("R.java");
        Files.writeString(route, """
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @Override
                    public void configure() throws Exception {
                        from("file:in").to("http:api");
                    }
                }
                """);
        // camel run binds a Spring @Service class and injects the CamelContext, whose model then skips every route
        Path other = dir.resolve("Other.java");
        Files.writeString(other, """
                import org.apache.camel.PropertyInject;

                @org.springframework.stereotype.Service
                public class Other {
                    @jakarta.inject.Inject
                    org.apache.camel.model.Model model;

                    @PropertyInject(value = "other.x", defaultValue = "1")
                    public void setX(String x) {
                        if (model != null) {
                            model.setRouteFilterPattern("nothing", null);
                        }
                    }
                }
                """);
        assertExit(0, dir.toString());
        assertThat(unwrapped()).contains(
                "Limits   Other.java: a Java class that is not a route builder, whose code gets the CamelContext"
                                         + " (Model)");
        // a plain @Service class is a bean of a class of the files given, which leaves the route checked
        Files.writeString(other, """
                @org.springframework.stereotype.Service
                public class Other {
                    public String hello(String name) {
                        return "Hello " + name;
                    }
                }
                """);
        assertExit(1, dir.toString());
        assertThat(unwrapped()).doesNotContain("Limits");
        Files.delete(other);
        // a CDI class of a route file, which camel run binds by @ApplicationScoped and injects
        Files.writeString(route, """
                import org.apache.camel.builder.RouteBuilder;

                @jakarta.enterprise.context.ApplicationScoped
                class Hook {
                    @jakarta.inject.Inject
                    org.apache.camel.model.Model model;

                    @jakarta.annotation.PostConstruct
                    void init() {
                        model.setRouteFilterPattern("nothing", null);
                    }
                }

                public class R extends RouteBuilder {
                    @Override
                    public void configure() throws Exception {
                        from("file:in").to("http:api");
                    }
                }
                """);
        assertExit(0, route.toString());
        assertThat(unwrapped()).contains(
                "Limits   R.java: bean Hook, from its @ApplicationScoped class, is of Hook, a class of the files given"
                                         + " whose code can get the CamelContext (@jakarta.inject.Inject"
                                         + " org.apache.camel.model.Model model)");
        // the same class without the CamelContext is a bean that leaves the route checked
        Files.writeString(route, """
                import org.apache.camel.builder.RouteBuilder;

                @jakarta.enterprise.context.ApplicationScoped
                class Hook {
                    @jakarta.annotation.PostConstruct
                    void init() {
                        System.out.println("hook");
                    }
                }

                public class R extends RouteBuilder {
                    @Override
                    public void configure() throws Exception {
                        from("file:in").to("http:api");
                    }
                }
                """);
        assertExit(1, route.toString());
        assertThat(unwrapped()).doesNotContain("Limits");
    }

    @Test
    void aRouteBuilderIsLimitedByWhatCamelInjectsNotByAnAnnotationOfItsClass(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("MyRoute.java");
        Files.writeString(dir.resolve("MyService.java"), """
                public class MyService {
                    public String hello(String name) {
                        return "Hello " + name;
                    }
                }
                """);
        String route = """
                import org.apache.camel.builder.RouteBuilder;

                %s
                public class MyRoute extends RouteBuilder {
                    %s
                    %s %s;

                    @Override
                    public void configure() throws Exception {
                        from("file:in").to("http:api");
                    }
                }
                """;
        for (String annotation : List.of("", "@org.springframework.stereotype.Component",
                "@jakarta.enterprise.context.ApplicationScoped")) {
            // a plain service of the files given gets the bean of its class, which is judged on its own
            for (String inject : List.of("@org.springframework.beans.factory.annotation.Autowired", "@jakarta.inject.Inject",
                    "@Autowired(required = false)")) {
                Files.writeString(file, route.formatted(annotation, inject, "MyService", "service"));
                assertExit(1, dir.toString());
                assertThat(unwrapped()).as(annotation + " " + inject).doesNotContain("Limits");
            }
            // the type argument of a wrapper is judged the same way
            Files.writeString(file, route.formatted(annotation, "@jakarta.inject.Inject", "java.util.List<MyService>",
                    "services"));
            assertExit(1, dir.toString());
            assertThat(unwrapped()).as(annotation + " List<MyService>").doesNotContain("Limits");
            // a wrapper of the CamelContext or of Object, one with no type argument, and each field of one declaration
            for (String[] member : List.of(
                    new String[] { "java.util.Optional<org.apache.camel.CamelContext>", "context" },
                    new String[] { "java.util.List<Object>", "context" },
                    new String[] { "java.util.Map<String,Object>", "context" },
                    new String[] { "java.util.List", "context" },
                    new String[] { "Object", "context, other" })) {
                Files.writeString(file, route.formatted(annotation, "@jakarta.inject.Inject", member[0], member[1]));
                assertExit(0, dir.toString());
                assertThat(unwrapped()).as(annotation + " " + member[0]).contains(
                        "Limits   MyRoute.java: a member that Camel injects as it configures the route builder"
                                                                                  + " (@jakarta.inject.Inject " + member[0]
                                                                                  + " context) may get the CamelContext");
            }
            // the CamelContext, a type of it, or a class it extends, whose model can skip every route
            for (String type : List.of("org.apache.camel.model.Model", "org.apache.camel.CamelContext", "Object",
                    "org.apache.camel.support.service.BaseService")) {
                Files.writeString(file, route.formatted(annotation, "@jakarta.inject.Inject", type, "context"));
                assertExit(0, dir.toString());
                assertThat(unwrapped()).as(annotation + " " + type).contains(
                        "Limits   MyRoute.java: a member that Camel injects as it configures the route builder"
                                                                             + " (@jakarta.inject.Inject " + type
                                                                             + " context) may get the CamelContext");
            }
            // an annotation with arguments injects as well
            for (String inject : List.of("@org.springframework.beans.factory.annotation.Autowired(required = false)",
                    "@org.apache.camel.BeanInject()", "@org.apache.camel.BeanInject(value = \"\")")) {
                Files.writeString(file, route.formatted(annotation, inject, "Object", "context"));
                assertExit(0, dir.toString());
                assertThat(unwrapped()).as(annotation + " " + inject).contains(
                        "Limits   MyRoute.java: a member that Camel injects as it configures the route builder (@");
            }
            // a class that verify cannot read is assumed to get a bean of its class, which leaves the routes checked
            for (String type : List.of("com.acme.Unknown", "BaseService")) {
                Files.writeString(file, route.formatted(annotation, "@jakarta.inject.Inject", type, "unknown"));
                assertExit(1, dir.toString());
                assertThat(unwrapped()).as(annotation + " " + type).doesNotContain("Limits").contains(
                        "Assumed  MyRoute.java: " + type.substring(type.lastIndexOf('.') + 1) + " (@jakarta.inject.Inject "
                                                                                                      + type
                                                                                                      + " unknown), which Camel injects, is of a class that verify cannot read, and is"
                                                                                                      + " assumed not to reach the CamelContext");
            }
        }
        // the shape of a Spring Boot route builder, with its service not given
        Files.delete(dir.resolve("MyService.java"));
        for (String annotation : List.of("@org.springframework.stereotype.Component",
                "@jakarta.enterprise.context.ApplicationScoped")) {
            Files.writeString(file, route.formatted(annotation, "@org.springframework.beans.factory.annotation.Autowired",
                    "MyService", "service"));
            assertExit(1, file.toString());
            assertThat(unwrapped()).as(annotation).doesNotContain("Limits").contains(
                    "Assumed  MyRoute.java: MyService (@org.springframework.beans.factory.annotation.Autowired MyService"
                                                                                     + " service), which Camel injects, is of a class that verify cannot read");
        }
    }
}
