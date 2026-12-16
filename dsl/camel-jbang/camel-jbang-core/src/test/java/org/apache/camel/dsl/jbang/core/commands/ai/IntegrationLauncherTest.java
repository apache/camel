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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class IntegrationLauncherTest {

    @Test
    void noFilesRunsEverySourceFileInTheDirectory(@TempDir Path dir) throws Exception {
        // the process is started without a shell, so nothing expands *, and camel run with no files looks for an
        // application.properties with camel.main.routesIncludePattern: the launcher lists the sources itself
        Files.writeString(dir.resolve("b.camel.yaml"), "- from:\n    uri: timer:tick\n    steps: []\n");
        Files.writeString(dir.resolve("a.camel.yaml"), "- from:\n    uri: timer:tock\n    steps: []\n");
        Files.writeString(dir.resolve("application.properties"), "x=1\n");
        Files.writeString(dir.resolve("README.md"), "not a source\n");
        Files.writeString(dir.resolve(".hidden.yaml"), "- from:\n    uri: timer:hidden\n    steps: []\n");
        Files.createDirectory(dir.resolve("sub.yaml"));
        assertThat(IntegrationLauncher.sourceFiles(dir))
                .containsExactly("a.camel.yaml", "application.properties", "b.camel.yaml");
        assertThat(IntegrationLauncher.runArguments(IntegrationLauncher.sourceFiles(dir), null, true, null))
                .containsExactly("run", "a.camel.yaml", "application.properties", "b.camel.yaml", "--dev",
                        "--prop=camel.main.?routesReloadInterval=500", "--logging-color=false");
        assertThat(IntegrationLauncher.sourceFiles(dir.resolve("nope"))).isEmpty();
    }

    /** CAMEL-24861: with no files given the directory is the app, so files added later are part of it. */
    @Test
    void noFilesRunsTheDirectoryAsTheApp() {
        assertThat(IntegrationLauncher.sourceDirArguments(null, true, null))
                .containsExactly("run", "--source-dir=.", "--dev", "--prop=camel.main.?routesReloadInterval=500",
                        "--logging-color=false");
        assertThat(IntegrationLauncher.sourceDirArguments("demo", false, List.of("--port=9000")))
                .containsExactly("run", "--source-dir=.", "--name=demo", "--logging-color=false", "--port=9000");
    }

    @Test
    void filesNameAndExtraArgumentsArePassedThrough() {
        assertThat(IntegrationLauncher.runArguments(List.of("a.camel.yaml", "application.properties"), "demo", true,
                List.of("--port=9000")))
                .containsExactly("run", "a.camel.yaml", "application.properties", "--dev",
                        "--prop=camel.main.?routesReloadInterval=500", "--name=demo", "--logging-color=false",
                        "--port=9000");
    }

    /**
     * A model ran its Citrus test with camel_run, and camel run started an integration with no routes
     * (test-citrus-orders of the benchmark): nothing is started, and the answer says to run it with camel test run.
     */
    @Test
    void aCitrusTestIsNotStarted(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("orders.camel.yaml"), "- from:\n    uri: timer:tick\n    steps: []\n");
        Path test = Files.createDirectories(dir.resolve("test"));
        Files.writeString(test.resolve("orders.citrus.it.yaml"), "name: orders-test\nactions: []\n");
        Supplier<List<String>> previous = IntegrationLauncher.camelCommand;
        IntegrationLauncher.camelCommand = () -> {
            throw new AssertionError("camel run is started");
        };
        try {
            JsonObject result = IntegrationLauncher.run(dir, List.of("test/orders.citrus.it.yaml"), "orders-test", true,
                    List.of());
            assertThat(result.getString("status")).isEqualTo("failed");
            assertThat(result.getString("error")).isEqualTo("test/orders.citrus.it.yaml is a Citrus test, not a route:"
                                                            + " run it with camel test run test/orders.citrus.it.yaml in"
                                                            + " the project directory, or with camel_test_run");
            assertThat(result.containsKey("command")).isFalse();
            assertThat(result.containsKey("pid")).isFalse();

            // the test folder as the directory to run (camel run --source-dir)
            result = IntegrationLauncher.run(test, List.of(), null, true, List.of());
            assertThat(result.getString("status")).isEqualTo("failed");
            assertThat(result.getString("error")).isEqualTo("orders.citrus.it.yaml is a Citrus test, not a route: run it"
                                                            + " with camel test run orders.citrus.it.yaml in the project"
                                                            + " directory, or with camel_test_run");
        } finally {
            IntegrationLauncher.camelCommand = previous;
        }
        // the route itself is no Citrus test
        assertThat(IntegrationLauncher.citrusTests(dir, List.of("orders.camel.yaml"))).isEmpty();
        assertThat(IntegrationLauncher.citrusTests(dir, null)).isEmpty();
    }

    /** A model may list every file of the project: the routes run, and the answer lists the test it skipped. */
    @Test
    void aCitrusTestGivenWithTheRoutesIsSkipped(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("orders.camel.yaml"), "- from:\n    uri: timer:tick\n    steps: []\n");
        Files.createDirectories(dir.resolve("test"));
        Files.writeString(dir.resolve("test/orders.citrus.it.yaml"), "name: orders-test\nactions: []\n");
        // a program that ends at once, in place of camel run, and a home of its own for its console output
        Path exit = Files.writeString(dir.resolve("Exit.java"), "class Exit { public static void main(String[] a) { } }");
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Path previousHome = CommandLineHelper.getHomeDir();
        Supplier<List<String>> previous = IntegrationLauncher.camelCommand;
        CommandLineHelper.useHomeDir(Files.createDirectories(dir.resolve("home")).toString());
        IntegrationLauncher.camelCommand = () -> List.of(java, exit.toString());
        try {
            JsonObject result = IntegrationLauncher.run(dir, List.of("orders.camel.yaml", "test/orders.citrus.it.yaml"),
                    "orders", true, List.of());

            assertThat(result.getString("command")).contains(" run orders.camel.yaml --dev")
                    .doesNotContain("orders.citrus.it.yaml");
            assertThat((JsonArray) result.get("skipped")).containsExactly("test/orders.citrus.it.yaml");
            assertThat(result.getString("message")).endsWith("Skipped: test/orders.citrus.it.yaml is a Citrus test, not a"
                                                             + " route: run it with camel test run"
                                                             + " test/orders.citrus.it.yaml in the project directory,"
                                                             + " or with camel_test_run.");
        } finally {
            IntegrationLauncher.camelCommand = previous;
            CommandLineHelper.useHomeDir(previousHome.toString());
        }
    }

    /**
     * CAMEL-25364: a failed start returns what went wrong, not the last stack frames of the runtime. The cause and the
     * first frame of the user's code are kept, the frames are counted.
     */
    @Test
    void failureOutputKeepsTheCauseNotTheFrames(@TempDir Path dir) throws Exception {
        StringBuilder out = new StringBuilder();
        out.append("2026-10-06 01:12:03.101  INFO 81990 --- [           main] org.apache.camel.main.MainSupport  :"
                   + " Apache Camel (JBang) 4.25.0-SNAPSHOT is starting\n");
        out.append("2026-10-06 01:12:04.552 ERROR 81990 --- [           main] org.apache.camel.main.MainSupport  :"
                   + " Failed to create route: order-generator at: >>> Bean[ref:orderNumber method:next] <<<\n");
        out.append("org.apache.camel.FailedToCreateRouteException: Failed to create route: order-generator\n");
        for (int i = 0; i < 30; i++) {
            out.append("\tat org.apache.camel.impl.engine.AbstractCamelContext.startingRoutes(AbstractCamelContext.java:")
                    .append(1196 + i).append(")\n");
        }
        out.append("Caused by: org.apache.camel.NoSuchBeanException: No bean could be found in the registry for:"
                   + " orderNumber\n");
        out.append("\tat org.apache.camel.component.bean.RegistryBean.getBean(RegistryBean.java:94)\n");
        out.append("\tat camel.example.OrderNumber.next(OrderNumber.java:12)\n");
        out.append("\t... 30 more\n");
        Path output = dir.resolve("camel-launch.log");
        Files.writeString(output, out.toString());

        String text = IntegrationLauncher.failureOutput(output);
        assertThat(text).contains("ERROR Failed to create route: order-generator at: >>> Bean[ref:orderNumber");
        assertThat(text).contains("org.apache.camel.FailedToCreateRouteException: Failed to create route: order-generator");
        assertThat(text).contains("Caused by: org.apache.camel.NoSuchBeanException: No bean could be found in the"
                                  + " registry for: orderNumber");
        assertThat(text).contains("at: camel.example.OrderNumber.next(OrderNumber.java:12)");
        assertThat(text).contains("(stack frames left out)");
        assertThat(text).doesNotContain("AbstractCamelContext.startingRoutes");
        // oldest first, as the console printed it
        assertThat(text.indexOf("is starting")).isLessThan(text.indexOf("Failed to create route"));
    }

    @Test
    void failureCauseIsTheErrorCamelRunPrintsAsItExits(@TempDir Path dir) throws Exception {
        // the console of camel run with a copy of the route in beans.yaml, next to the route file
        String duplicate = "Failed to create route because: Duplicate route ids detected: order-generator. Please correct"
                           + " ids to be unique among all your routes.";
        StringBuilder out = new StringBuilder();
        out.append("Running integration with the following configuration:\n    --kamelets-version=4.22.1\n");
        out.append("2026-10-17 11:03:43.201  INFO 81710 --- [           main] org.apache.camel.main.MainSupport   :"
                   + " Apache Camel (JBang) 4.25.0-SNAPSHOT is starting\n");
        out.append("2026-10-17 11:03:43.640  WARN 81710 --- [           main] sl.yaml.common.YamlDeserializerBase :"
                   + " YAML DSL compact notation detected in: file:./beans.yaml\n");
        out.append("2026-10-17 11:03:43.652 ERROR 81710 --- [           main] org.apache.camel.main.MainSupport   :"
                   + " Error starting Camel: org.apache.camel.FailedToCreateRouteException: " + duplicate + "\n");
        out.append("org.apache.camel.FailedToCreateRouteException: ").append(duplicate).append('\n');
        out.append("\tat org.apache.camel.main.RoutesConfigurer.addDiscoveredRoutes(RoutesConfigurer.java:385)\n");
        out.append("\tat main.CamelJBang.main(CamelJBang.java:38)\n");
        out.append("ERROR: ").append(duplicate).append('\n');
        out.append("org.apache.camel.FailedToCreateRouteException: ").append(duplicate).append('\n');
        out.append("\tat org.apache.camel.main.RoutesConfigurer.addDiscoveredRoutes(RoutesConfigurer.java:385)\n");
        Path output = dir.resolve("camel-launch.log");
        Files.writeString(output, out.toString());

        assertThat(IntegrationLauncher.failureCause(output)).isEqualTo(duplicate);
    }

    @Test
    void failureCauseWithoutTheErrorLineIsTheFirstLoggedException(@TempDir Path dir) throws Exception {
        Path output = dir.resolve("camel-launch.log");
        Files.writeString(output, "2026-10-06 01:12:03.101  INFO 81990 --- [           main] o.a.c.main.MainSupport  :"
                                  + " Apache Camel (JBang) 4.25.0-SNAPSHOT is starting\n"
                                  + "2026-10-06 01:12:04.552 ERROR 81990 --- [           main] o.a.c.main.MainSupport  :"
                                  + " Failed to create route: order-generator\n"
                                  + "org.apache.camel.FailedToCreateRouteException: Failed to create route: order-generator"
                                  + " because of No bean could be found in the registry for: orderNumber\n"
                                  + "\tat org.apache.camel.impl.engine.AbstractCamelContext.start(AbstractCamelContext.java:1)\n");
        assertThat(IntegrationLauncher.failureCause(output))
                .isEqualTo("Failed to create route: order-generator because of No bean could be found in the registry for:"
                           + " orderNumber");

        // an ERROR record without an exception in the lines after it: the cause is its message
        Files.writeString(output, "2026-10-06 01:12:04.552 ERROR 81990 --- [           main] o.a.c.main.MainSupport  :"
                                  + " Route start failed due to missing bean\n"
                                  + "\tat some.Frame(Frame.java:1)\n");
        assertThat(IntegrationLauncher.failureCause(output)).isEqualTo("Route start failed due to missing bean");

        // nothing that names an error: no cause, the output says what it says
        Files.writeString(output, "Downloading dependency org.example:missing:1.0\n");
        assertThat(IntegrationLauncher.failureCause(output)).isNull();
    }

    /**
     * CAMEL-25364: an exception message over several lines is kept, such as the diagnostics of a Java class that does
     * not compile: they are continuation lines in the same block as the frames, and this output is the only copy.
     */
    @Test
    void failureOutputKeepsAMessageOverSeveralLines(@TempDir Path dir) throws Exception {
        String out = "2026-10-06 01:12:04.552 ERROR 81990 --- [           main] org.apache.camel.main.KameletMain  :"
                     + " Error starting Camel: org.joor.ReflectException: Compilation error:\n"
                     + "org.joor.ReflectException: Compilation error:\n"
                     + "/work/OrderNumber.java:12: error: cannot find symbol\n"
                     + "        return prefix + counter.incrementAndGet();\n"
                     + "  symbol:   variable counter\n"
                     + "\tat org.joor.Compile.compile(Compile.java:178)\n"
                     + "\tat org.apache.camel.dsl.java.joor.MultiCompile.compileUnit(MultiCompile.java:207)\n"
                     + "\tat org.apache.camel.main.KameletMain.run(KameletMain.java:512)\n";
        Path output = dir.resolve("camel-launch.log");
        Files.writeString(output, out);

        String text = IntegrationLauncher.failureOutput(output);
        assertThat(text).contains("ERROR Error starting Camel: org.joor.ReflectException: Compilation error:");
        assertThat(text).contains("/work/OrderNumber.java:12: error: cannot find symbol");
        assertThat(text).contains("symbol:   variable counter");
        assertThat(text).contains("(stack frames left out)");
        assertThat(text).doesNotContain("MultiCompile.compileUnit(");
    }

    /**
     * CAMEL-25364: output with no log records is returned as it is, with its end, where a launcher prints its error.
     */
    @Test
    void failureOutputWithoutLogRecordsKeepsTheEnd(@TempDir Path dir) throws Exception {
        StringBuilder out = new StringBuilder();
        for (int i = 1; i <= 60; i++) {
            out.append("Downloading dependency ").append(i).append('\n');
        }
        out.append("Cannot find dependency org.example:missing:1.0\n");
        Path output = dir.resolve("camel-launch.log");
        Files.writeString(output, out.toString());
        assertThat(IntegrationLauncher.failureOutput(output)).contains("Downloading dependency 60")
                .endsWith("Cannot find dependency org.example:missing:1.0");
    }

    /** CAMEL-25364: console output that is not UTF-8 (a Windows code page) is still returned. */
    @Test
    void failureOutputThatIsNotUtf8IsKept(@TempDir Path dir) throws Exception {
        Path output = dir.resolve("camel-launch.log");
        // C:\Users\Jörg in ISO-8859-1: the ö is a single byte that is not valid UTF-8
        Files.write(output, "Cannot read C:\\Users\\J\u00f6rg\\route.camel.yaml\n".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(IntegrationLauncher.failureOutput(output)).contains("Cannot read C:\\Users\\J").contains("rg\\route");
    }

    @Test
    void failureOutputOfPlainTextIsKept(@TempDir Path dir) throws Exception {
        Path output = dir.resolve("camel-launch.log");
        Files.writeString(output, "Cannot find dependency org.example:missing:1.0\n");
        assertThat(IntegrationLauncher.failureOutput(output)).isEqualTo("Cannot find dependency org.example:missing:1.0");
    }

    /**
     * CAMEL-25561: a failed restart leaves the integration stopped; camel_run without a name starts it again under the
     * name it had, not the default one from the first file, so what finds it by its name still does.
     */
    @Test
    void camelRunKeepsTheNameOfAnIntegrationWhoseRestartFailed(@TempDir Path dir) throws Exception {
        Path other = Files.createDirectory(dir.resolve("other"));
        Path app = Files.createDirectory(dir.resolve("app"));
        assertThat(IntegrationLauncher.runName(app, null)).isNull();
        assertThat(IntegrationLauncher.stoppedByRestart(app, "run-order-generator")).isTrue();
        assertThat(IntegrationLauncher.runName(app, null)).isEqualTo("run-order-generator");
        assertThat(IntegrationLauncher.runName(app, " ")).isEqualTo("run-order-generator");
        // the same directory written another way
        assertThat(IntegrationLauncher.runName(other.resolve("../app"), null)).isEqualTo("run-order-generator");
        // a name given is the name
        assertThat(IntegrationLauncher.runName(app, "order-generator")).isEqualTo("order-generator");
        assertThat(IntegrationLauncher.runName(other, null)).isNull();
        // without the directory or the name there is nothing to keep
        assertThat(IntegrationLauncher.stoppedByRestart(null, "run-order-generator")).isFalse();
        assertThat(IntegrationLauncher.stoppedByRestart(other, null)).isFalse();
        assertThat(IntegrationLauncher.runName(other, null)).isNull();
    }

    /**
     * Started with --source-dir, the integration watches its directory; started with its own files, only those: camel
     * run puts a template or a script on the classpath, not in the reload pattern.
     */
    @Test
    void anIntegrationStartedWithItsOwnFilesWatchesOnlyThose() {
        List<String> sourceDir = List.of("run", "--source-dir=.", "--dev");
        assertThat(IntegrationLauncher.watchesFile(sourceDir, "templates/letter.ftl")).isTrue();
        List<String> ownFiles = List.of("run", "order.camel.yaml", "routes/stock.groovy", "--dev");
        assertThat(IntegrationLauncher.watchesFile(ownFiles, "letter.ftl")).isFalse();
        assertThat(IntegrationLauncher.watchesFile(ownFiles, "mapping.groovy")).isFalse();
        assertThat(IntegrationLauncher.watchesFile(ownFiles, "routes/stock.groovy")).isTrue();
        assertThat(IntegrationLauncher.watchesFile(List.of("run", "*", "--dev"), "letter.ftl")).isTrue();
        // the command line cannot be read: waited for, as before
        assertThat(IntegrationLauncher.watchesFile(null, "letter.ftl")).isTrue();
    }
}
