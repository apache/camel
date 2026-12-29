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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.RouteInfo;
import org.apache.camel.dsl.jbang.core.commands.CamelCommandBaseTestSupport;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * route-diagram, route-topology and route-structure read Java source files with the Java DSL parser (CAMEL-25565): the
 * routes are dumped from a CamelContext that is never started, so nothing is compiled and a source that does not
 * compile (here: a processor class that does not exist) still gets its diagram.
 */
class RouteActionJavaSourceTest extends CamelCommandBaseTestSupport {

    @BeforeEach
    @Override
    public void setup() throws Exception {
        super.setup();
        useTestWorkDir();
    }

    private static final String ORDERS = """
            import org.apache.camel.builder.RouteBuilder;

            public class Orders extends RouteBuilder {
                @Override
                public void configure() {
                    from("timer:orders").routeId("intake")
                        .setBody(constant("order"))
                        .process(exchange -> exchange.getMessage().setHeader("checked", true))
                        .to("direct:billing");
                }
            }
            """;

    private static final String BILLING = """
            import org.apache.camel.builder.RouteBuilder;

            public class Billing extends RouteBuilder {
                @Override
                public void configure() {
                    from("direct:billing").routeId("billing")
                        .process(new NoSuchProcessor())
                        .log("${body}");
                }
            }
            """;

    private static final String MIXED = """
            import org.apache.camel.builder.RouteBuilder;

            public class Mixed extends RouteBuilder {
                @Override
                public void configure() {
                    from("timer:tick").routeId("named")
                        .to("direct:next");

                    from("direct:next")
                        .log("${body}");
                }
            }
            """;

    @Test
    void diagramReadsJavaRoutesWithoutCompilingThem(@TempDir Path dir) throws Exception {
        Path orders = write(dir, "Orders.java", ORDERS);
        Path billing = write(dir, "Billing.java", BILLING);
        StringPrinter printer = new StringPrinter();
        CamelRouteDiagramAction command
                = new CamelJBangMain().withPrinter(printer).command(new CamelRouteDiagramAction());

        List<RouteInfo> routes = command.doCallSource(List.of(orders.toString(), billing.toString()));

        assertThat(routes).extracting(r -> r.routeId).containsExactlyInAnyOrder("intake", "billing");
        RouteInfo intake = routes.stream().filter(r -> "intake".equals(r.routeId)).findFirst().orElseThrow();
        // the lambda is a placeholder step, so the route keeps all its steps
        assertThat(intake.nodes).extracting(n -> n.type).contains("from", "setBody", "process", "to");
        // a warning on stderr, not part of the output
        assertThat(printer.getStderr())
                .contains("WARN: Routes read without compiling them")
                .contains("Orders.java:")
                .contains("a lambda or method reference");
    }

    @Test
    void diagramCompilesWithCompileOption(@TempDir Path dir) {
        Path missing = dir.resolve("Missing.java");
        StringPrinter printer = new StringPrinter();
        CamelRouteDiagramAction command
                = new CamelJBangMain().withPrinter(printer).command(new CamelRouteDiagramAction());
        command.compile = true;

        // the existence check comes first, also when compiling
        assertThatThrownBy(() -> command.doCallSource(List.of(missing.toString())))
                .isInstanceOf(CliException.class)
                .hasMessage("File does not exist: " + missing)
                .extracting(e -> ((CliException) e).getExitCode()).isEqualTo(CliExitCode.FILE_NOT_FOUND);
    }

    @Test
    void diagramReportsJavaSourceWithoutRoutes(@TempDir Path dir) throws Exception {
        Path helper = write(dir, "Helper.java", """
                public class Helper {
                    public static String name() {
                        return "helper";
                    }
                }
                """);
        StringPrinter printer = new StringPrinter();
        CamelRouteDiagramAction command
                = new CamelJBangMain().withPrinter(printer).command(new CamelRouteDiagramAction());

        assertThat(command.doCallSource(List.of(helper.toString()))).isNull();
        assertThat(printer.getOutput())
                .contains("No routes found")
                .contains("Helper.java has no routes the parser can read")
                .contains("--compile");
    }

    @Test
    void topologyLinksJavaRoutesOfSeveralFiles(@TempDir Path dir) throws Exception {
        Path orders = write(dir, "Orders.java", ORDERS);
        Path billing = write(dir, "Billing.java", BILLING);
        StringPrinter printer = new StringPrinter();
        CamelRouteTopologyAction command
                = new CamelJBangMain().withPrinter(printer).command(new CamelRouteTopologyAction());
        command.files = List.of(orders.toString(), billing.toString());
        command.jsonOutput = true;

        int exit = command.doCall();

        assertThat(exit).isZero();
        // with --json only the JSON is on stdout, and the parts the parser could not read are listed in it (and on
        // stderr, as a warning)
        JsonObject topology = (JsonObject) Jsoner.deserialize(printer.getStdout());
        assertThat(printer.getStderr()).contains("WARN: Routes read without compiling them");
        JsonArray edges = (JsonArray) topology.get("edges");
        assertThat(edges).hasSize(1);
        JsonObject edge = (JsonObject) edges.get(0);
        assertThat(edge.getString("fromRouteId")).isEqualTo("intake");
        assertThat(edge.getString("toRouteId")).isEqualTo("billing");
        JsonArray unread = (JsonArray) topology.get("unread");
        assertThat(unread).isNotEmpty();
        assertThat(unread.get(0).toString()).contains("Orders.java:");
    }

    @Test
    void topologyHasTheOperationsOfTheRestDsl(@TempDir Path dir) throws Exception {
        Path api = write(dir, "Api.java", """
                import org.apache.camel.builder.RouteBuilder;

                public class Api extends RouteBuilder {
                    @Override
                    public void configure() {
                        onException(Exception.class).to("direct:failed");

                        rest("/orders")
                            .get().to("direct:list")
                            .post().routeId("create").to("direct:create");

                        from("direct:list").routeId("list").setBody(constant("[]"));
                        from("direct:create").routeId("createOrder").to("direct:list");
                        from("direct:failed").routeId("failed").setBody(constant("failed"));
                    }
                }
                """);
        JsonObject topology = topology(new StringPrinter(), api);

        assertThat(from(topology)).containsExactly(
                "direct:list", "direct:create", "direct:failed", "rest:get:/orders", "rest:post:/orders");
        // a route the operation has no id for gets one, as when Camel starts
        String list = routeId(topology, "rest:get:/orders");
        assertThat(routeId(topology, "rest:post:/orders")).isEqualTo("create");
        assertThat(edges(topology, "call")).containsExactlyInAnyOrder(
                list + " -> list", "create -> createOrder", "createOrder -> list");
        // what the route builder declares for all its routes is for those of the Rest DSL too
        assertThat(edges(topology, "error")).contains(list + " -> failed", "create -> failed");
        assertThat(topology.getJsonArray("externalEndpoints")).extracting(e -> ((JsonObject) e).getString("uri"))
                .containsExactly("rest:get:/orders", "rest:post:/orders");
        assertThat(topology).doesNotContainKey("unread");
    }

    @Test
    void topologyOfOnlyARestDsl(@TempDir Path dir) throws Exception {
        Path api = write(dir, "Api.java", """
                import org.apache.camel.builder.RouteBuilder;

                public class Api extends RouteBuilder {
                    @Override
                    public void configure() {
                        restConfiguration().port("{{my.port}}").apiContextPath("/api-doc");
                        rest("/orders").get().to("direct:list").post().to("direct:list");
                    }
                }
                """);

        assertThat(from(topology(new StringPrinter(), api))).containsExactly("rest:get:/orders", "rest:post:/orders");
    }

    @Test
    void topologyOfAContractFirstRestDsl(@TempDir Path dir) throws Exception {
        write(dir, "petstore.json", """
                {"openapi": "3.0.2", "info": {"title": "t", "version": "1"},
                 "paths": {"/pets": {"get": {"operationId": "getPets"}}}}
                """);
        Path api = write(dir, "Api.java", """
                import org.apache.camel.builder.RouteBuilder;

                public class Api extends RouteBuilder {
                    @Override
                    public void configure() {
                        rest().openApi().specification("petstore.json").routeId("petstore");
                        from("direct:getPets").routeId("getPets").setBody(constant("[]"));
                    }
                }
                """);
        JsonObject topology = topology(new StringPrinter(), api);

        assertThat(from(topology)).containsExactly("direct:getPets", "rest-openapi:petstore.json");
        assertThat(edges(topology, "call")).containsExactly("petstore -> getPets");
    }

    @Test
    void topologyTellsWhichRestHasNoRoutes(@TempDir Path dir) throws Exception {
        Path api = write(dir, "Api.java", """
                import org.apache.camel.builder.RouteBuilder;

                public class Api extends RouteBuilder {
                    @Override
                    public void configure() {
                        rest("/twice").get().to("direct:a").get().to("direct:b");
                        rest("/once").get().to("direct:a");
                    }
                }
                """);
        StringPrinter printer = new StringPrinter();
        JsonObject topology = topology(printer, api);

        assertThat(from(topology)).containsExactly("rest:get:/once");
        assertThat(topology.getJsonArray("unread")).singleElement().asString()
                .contains("Api.java:6 rest(/twice)", "Duplicate verb");
        assertThat(printer.getStderr()).contains("rest(/twice)");
    }

    @Test
    void structureLeavesOutTheRoutesOfTheRestDsl(@TempDir Path dir) throws Exception {
        Path api = write(dir, "Api.java", """
                import org.apache.camel.builder.RouteBuilder;

                public class Api extends RouteBuilder {
                    @Override
                    public void configure() {
                        rest("/orders").get().to("direct:list");
                        from("direct:list").routeId("list").setBody(constant("[]"));
                    }
                }
                """);
        CamelRouteDiagramAction command
                = new CamelJBangMain().withPrinter(new StringPrinter()).command(new CamelRouteDiagramAction());

        // as with --compile
        assertThat(command.doCallSource(List.of(api.toString()))).extracting(r -> r.routeId).containsExactly("list");
    }

    @Test
    void aSavedTextTopologyHasNoColorCodes(@TempDir Path dir) throws Exception {
        Path orders = write(dir, "Orders.java", ORDERS.replace("direct:billing", "kafka:billing"));
        Path saved = dir.resolve("topology.txt");
        CamelRouteTopologyAction command
                = new CamelJBangMain().withPrinter(new StringPrinter()).command(new CamelRouteTopologyAction());
        command.files = List.of(orders.toString());
        command.theme = "unicode";
        command.external = true;
        command.output = saved.toString();

        assertThat(command.doCall()).isZero();
        assertThat(saved).content().contains("kafka:billing").doesNotContain("\u001b");
    }

    private static JsonObject topology(StringPrinter printer, Path file) throws Exception {
        CamelRouteTopologyAction command
                = new CamelJBangMain().withPrinter(printer).command(new CamelRouteTopologyAction());
        command.files = List.of(file.toString());
        command.jsonOutput = true;
        assertThat(command.doCall()).isZero();
        return (JsonObject) Jsoner.deserialize(printer.getStdout());
    }

    private static List<String> from(JsonObject topology) {
        return topology.getJsonArray("nodes").stream().map(n -> ((JsonObject) n).getString("from")).toList();
    }

    private static String routeId(JsonObject topology, String from) {
        return topology.getJsonArray("nodes").stream().map(JsonObject.class::cast)
                .filter(n -> from.equals(n.getString("from"))).findFirst().orElseThrow().getString("routeId");
    }

    private static List<String> edges(JsonObject topology, String kind) {
        return topology.getJsonArray("edges").stream().map(JsonObject.class::cast)
                .filter(e -> kind.equals(e.getString("kind")))
                .map(e -> e.getString("fromRouteId") + " -> " + e.getString("toRouteId")).toList();
    }

    @Test
    void structureReadsJavaRoutesWithoutCompilingThem(@TempDir Path dir) throws Exception {
        Path billing = write(dir, "Billing.java", BILLING);
        StringPrinter printer = new StringPrinter();
        CamelRouteStructureAction command
                = new CamelJBangMain().withPrinter(printer).command(new CamelRouteStructureAction());
        command.name = billing.toString();

        int exit = command.doCall();

        assertThat(exit).isZero();
        assertThat(printer.getOutput())
                .contains("Source: Billing.java")
                .contains("billing")
                .contains("direct:billing")
                .contains("an object created in the route");
    }

    @Test
    void diagramReadsJavaRoutesWithoutRouteId(@TempDir Path dir) throws Exception {
        Path mixed = write(dir, "Mixed.java", MIXED);
        StringPrinter printer = new StringPrinter();
        CamelRouteDiagramAction command
                = new CamelJBangMain().withPrinter(printer).command(new CamelRouteDiagramAction());

        List<RouteInfo> routes = command.doCallSource(List.of(mixed.toString()));

        // the route without an id gets one, as when Camel starts, and the named route is kept
        assertThat(routes).extracting(r -> r.routeId).hasSize(2).contains("named").doesNotContainNull();
    }

    @Test
    void structureReadsJavaRouteWithoutRouteId(@TempDir Path dir) throws Exception {
        Path mixed = write(dir, "Mixed.java", MIXED);
        StringPrinter printer = new StringPrinter();
        CamelRouteStructureAction command
                = new CamelJBangMain().withPrinter(printer).command(new CamelRouteStructureAction());
        command.name = mixed.toString();
        // the default of --sort (two routes are sorted)
        command.sort = "name";

        int exit = command.doCall();

        assertThat(exit).isZero();
        assertThat(printer.getOutput())
                .contains("Source: Mixed.java")
                .contains("named")
                .contains("timer:tick")
                .contains("direct:next");
    }

    @Test
    void structureHasTheChecksumTheRouteHasWhenItRuns(@TempDir Path dir) throws Exception {
        Path orders = write(dir, "Orders.java", """
                import org.apache.camel.builder.RouteBuilder;

                public class Orders extends RouteBuilder {
                    @Override
                    public void configure() {
                        from("direct:orders").routeId("orders")
                            .choice()
                                .when(simple("${header.vip} == true")).to("seda:vip")
                                .otherwise().to("seda:orders")
                            .end()
                            .log("${body}");
                    }
                }
                """);
        StringPrinter printer = new StringPrinter();
        CamelRouteStructureAction command
                = new CamelJBangMain().withPrinter(printer).command(new CamelRouteStructureAction());
        command.name = orders.toString();
        command.jsonOutput = true;

        assertThat(command.doCall()).isZero();
        JsonObject structure = Jsoner.deserialize(printer.getOutput(), new JsonObject());
        JsonObject route = ((JsonArray) structure.getCollection("routes")).getMap(0);
        String read = route.getString("checksum");

        // the same route, compiled and added to a CamelContext as when it runs
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:orders").routeId("orders")
                            .choice()
                            .when(simple("${header.vip} == true")).to("seda:vip")
                            .otherwise().to("seda:orders")
                            .end()
                            .log("${body}");
                }
            });
            String running = ((ModelCamelContext) context).getRouteDefinition("orders").getChecksum();
            assertThat(read).isNotNull().isEqualTo(running);
        }

        // the text shows it under the source
        printer = new StringPrinter();
        command = new CamelJBangMain().withPrinter(printer).command(new CamelRouteStructureAction());
        command.name = orders.toString();
        assertThat(command.doCall()).isZero();
        assertThat(printer.getOutput()).contains("Source: Orders.java", "Checksum: " + read);
    }

    private static Path write(Path dir, String name, String content) throws Exception {
        Path file = dir.resolve(name);
        Files.writeString(file, content);
        return file;
    }
}
