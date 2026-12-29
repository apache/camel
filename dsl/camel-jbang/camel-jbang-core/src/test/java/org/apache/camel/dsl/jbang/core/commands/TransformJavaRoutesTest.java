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
package org.apache.camel.dsl.jbang.core.commands;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-25202: camel transform route reads Java routes without compiling them, and writes what the same routes compiled
 * and dumped give.
 */
class TransformJavaRoutesTest {

    private static final String ORDERS = """
            import org.apache.camel.builder.RouteBuilder;

            public class Orders extends RouteBuilder {
                private static final String QUEUE = "orders";

                @Override
                public void configure() {
                    from("direct:orders").routeId("intake").description("Order entry point")
                        .setHeader("source").constant("web")
                        .choice()
                            .when(simple("${header.vip} == true"))
                                .to("seda:" + QUEUE + "-vip")
                            .otherwise()
                                .to("seda:" + QUEUE)
                        .end()
                        .log("${body}");

                    from("direct:audit").routeId("audit")
                        .split(body().tokenize(","))
                            .to("mock:audit")
                        .end();
                }
            }
            """;

    /** What camel transform route wrote for these routes before, compiling them (Camel 4.23). */
    private static final String YAML = """
            - route:
                id: intake
                description: Order entry point
                from:
                  uri: direct
                  parameters:
                    name: orders
                  steps:
                    - setHeader:
                        name: source
                        expression:
                          constant:
                            expression: web
                    - choice:
                        when:
                          - expression:
                              simple:
                                expression: "${header.vip} == true"
                            steps:
                              - to:
                                  uri: seda
                                  parameters:
                                    name: orders-vip
                        otherwise:
                          steps:
                            - to:
                                uri: seda
                                parameters:
                                  name: orders
                    - log:
                        message: "${body}"
            - route:
                id: audit
                from:
                  uri: direct
                  parameters:
                    name: audit
                  steps:
                    - split:
                        expression:
                          expressionDefinition:
                            expression: "tokenize(simple{${body}}, ,)"
                        steps:
                          - to:
                              uri: mock
                              parameters:
                                name: audit
            """;

    @TempDir
    Path dir;

    @Test
    void writesWhatCompilingTheRoutesGives() throws Exception {
        Path source = Files.writeString(dir.resolve("Orders.java"), ORDERS);
        Path out = dir.resolve("out.yaml");
        TransformJavaRoutes.Result result = TransformJavaRoutes.transform(List.of(source.toString()), "yaml", out.toString(),
                true);
        assertThat(result.transformed()).as(result.reason()).isTrue();
        assertThat(Files.readString(out)).isEqualToIgnoringNewLines(YAML);

        Path xml = dir.resolve("out.xml");
        assertThat(TransformJavaRoutes.transform(List.of(source.toString()), "xml", xml.toString(), true).transformed())
                .isTrue();
        assertThat(Files.readString(xml)).contains("<route id=\"intake\" description=\"Order entry point\">",
                "<constant>web</constant>", "<to uri=\"seda:orders-vip\"/>");
    }

    @Test
    void aDirectoryGetsAFileNamedAfterEachSource() throws Exception {
        Path source = Files.writeString(dir.resolve("Orders.java"), ORDERS);
        Path out = dir.resolve("out");
        assertThat(TransformJavaRoutes.transform(List.of(source.toString()), "yaml", out.toString(), true).transformed())
                .isTrue();
        assertThat(out.resolve("Orders.yaml")).exists();
    }

    @Test
    void aRouteThatCannotBeReadIsCompiled() throws Exception {
        Path source = Files.writeString(dir.resolve("Hey.java"), """
                public class Hey extends org.apache.camel.builder.RouteBuilder {
                    @Override
                    public void configure() {
                        from("timer:java").process(e -> e.getMessage().setBody("Hello")).log("${body}");
                    }
                }
                """);
        Path out = dir.resolve("out.yaml");
        TransformJavaRoutes.Result result = TransformJavaRoutes.transform(List.of(source.toString()), "yaml", out.toString(),
                true);
        assertThat(result.transformed()).isFalse();
        assertThat(result.reason()).contains("Hey.java:4").contains("lambda");
        assertThat(out).doesNotExist();
    }

    @Test
    void onlyJavaSources() throws Exception {
        Path java = Files.writeString(dir.resolve("Orders.java"), ORDERS);
        Path yaml = Files.writeString(dir.resolve("r.camel.yaml"), "- route: {}");
        assertThat(TransformJavaRoutes.applies(List.of(java.toString()))).isTrue();
        assertThat(TransformJavaRoutes.applies(List.of(java.toString(), yaml.toString()))).isFalse();
        assertThat(TransformJavaRoutes.applies(List.of())).isFalse();
    }

    /** What a route builder declares for all its routes. */
    private static final String FOR_ALL_ROUTES = """
            import org.apache.camel.builder.RouteBuilder;

            public class All extends RouteBuilder {
                @Override
                public void configure() {
                    errorHandler(deadLetterChannel("mock:dead").maximumRedeliveries(2));
                    onException(IllegalArgumentException.class).handled(true).to("mock:iae");
                    onCompletion().onCompleteOnly().to("mock:done");
                    intercept().log("step");
                    interceptFrom("direct:*").log("in");
                    interceptSendToEndpoint("mock:c").to("mock:instead");

                    from("direct:a").routeId("a").to("mock:b");
                    from("direct:c").routeId("c").errorHandler(noErrorHandler()).to("mock:c");
                }
            }
            """;

    @Test
    void whatTheRouteBuilderDeclaresForAllItsRoutesIsKeptInYaml() throws Exception {
        // CAMEL-28953: only the routes were written, so they had no error handling
        String yaml = transform("All.java", FOR_ALL_ROUTES, "yaml");
        // once, before the routes
        assertThat(yaml).containsOnlyOnce("- onException:").containsOnlyOnce("java.lang.IllegalArgumentException")
                .containsOnlyOnce("- onCompletion:").containsOnlyOnce("- intercept:")
                .containsOnlyOnce("- interceptFrom:").containsOnlyOnce("- interceptSendToEndpoint:");
        assertThat(yaml.indexOf("- onException:")).isLessThan(yaml.indexOf("- route:"));
        // the error handler too, for the routes without their own
        assertThat(yaml).startsWith("- errorHandler:").containsOnlyOnce("deadLetterChannel:")
                .contains("deadLetterUri: mock:dead", "maximumRedeliveries: 2");
        String a = yaml.substring(yaml.indexOf("id: a"), yaml.indexOf("id: c"));
        String c = yaml.substring(yaml.indexOf("id: c"));
        assertThat(a).doesNotContain("errorHandler:");
        assertThat(c).contains("noErrorHandler:");
    }

    @Test
    void whatTheRouteBuilderDeclaresForAllItsRoutesIsKeptInXml() throws Exception {
        String xml = transform("All.java", FOR_ALL_ROUTES, "xml");
        String a = xml.substring(xml.indexOf("<route id=\"a\""), xml.indexOf("<route id=\"c\""));
        assertThat(a).contains("<deadLetterChannel deadLetterUri=\"mock:dead\"", "maximumRedeliveries=\"2\"",
                "<exception>java.lang.IllegalArgumentException</exception>", "<onCompletion onCompleteOnly=\"true\"",
                "<intercept>", "<interceptFrom uri=\"direct:*\">", "<interceptSendToEndpoint uri=\"mock:c\">");
    }

    @Test
    void eachFileKeepsItsOwnErrorHandling() throws Exception {
        Path all = Files.writeString(dir.resolve("All.java"), FOR_ALL_ROUTES);
        Path orders = Files.writeString(dir.resolve("Orders.java"), ORDERS);
        Path out = dir.resolve("out");
        assertThat(TransformJavaRoutes.transform(List.of(all.toString(), orders.toString()), "yaml", out.toString(), true)
                .transformed()).isTrue();
        assertThat(Files.readString(out.resolve("All.yaml"))).contains("- onException:");
        assertThat(Files.readString(out.resolve("Orders.yaml"))).isEqualToIgnoringNewLines(YAML);
    }

    @Test
    void eachRouteBuilderOfAFileKeepsItsOwnErrorHandling() throws Exception {
        String java = """
                import org.apache.camel.builder.LambdaRouteBuilder;

                public class Routes {
                    public LambdaRouteBuilder first() {
                        return rb -> {
                            rb.onException(IllegalStateException.class).handled(true).to("mock:failed");
                            rb.from("direct:one").routeId("one").to("mock:1");
                        };
                    }

                    public LambdaRouteBuilder second() {
                        return rb -> rb.from("direct:two").routeId("two").to("mock:2");
                    }
                }
                """;
        String xml = transform("Routes.java", java, "xml");
        assertThat(xml).containsOnlyOnce("<onException>");
        assertThat(xml.indexOf("<onException>")).isBetween(xml.indexOf("id=\"one\""), xml.indexOf("id=\"two\""));

        // in YAML it is for all the routes of the file: said
        Path source = dir.resolve("Routes.java");
        assertThat(TransformJavaRoutes.transform(List.of(source.toString()), "yaml", dir.resolve("r.yaml").toString(), true)
                .notes()).singleElement().asString().contains("several route builders");
        assertThat(TransformJavaRoutes.transform(List.of(source.toString()), "xml", dir.resolve("r.xml").toString(), true)
                .notes()).isEmpty();
    }

    @Test
    void aRouteConfigurationIsNotMergedIntoTheRoutes() throws Exception {
        String xml = transform("Configured.java", """
                public class Configured extends org.apache.camel.builder.RouteConfigurationBuilder {
                    @Override
                    public void configuration() {
                        routeConfiguration("retry").onException(Exception.class).handled(true).to("mock:failed");
                    }

                    @Override
                    public void configure() {
                        from("direct:a").routeId("a").routeConfigurationId("retry").to("mock:b");
                    }
                }
                """, "xml");
        assertThat(xml).contains("<routeConfiguration id=\"retry\"").containsOnlyOnce("<onException>");
        assertThat(xml.substring(xml.indexOf("<route id"))).startsWith("<route id=\"a\"").contains("mock:b");
    }

    @Test
    void anInterceptFromThatNeedsThePropertiesIsCompiled() throws Exception {
        String java = """
                public class In extends org.apache.camel.builder.RouteBuilder {
                    @Override
                    public void configure() {
                        interceptFrom("direct:*").log("in");
                        from("{{in}}").to("mock:b");
                    }
                }
                """;
        Path source = Files.writeString(dir.resolve("In.java"), java);
        Path out = dir.resolve("out.yaml");
        TransformJavaRoutes.Result result
                = TransformJavaRoutes.transform(List.of(source.toString()), "yaml", out.toString(), true);
        assertThat(result.transformed()).isFalse();
        assertThat(result.reason()).contains("In.java", "interceptFrom(\"direct:*\")", "{{in}}", "property placeholder");
        assertThat(out).doesNotExist();
    }

    @Test
    void placeholdersAreKept() throws Exception {
        String yaml = transform("Placeholders.java", """
                public class Placeholders extends org.apache.camel.builder.RouteBuilder {
                    @Override
                    public void configure() {
                        onException(Exception.class).maximumRedeliveries("{{retries}}").to("{{failed}}");
                        interceptSendToEndpoint("{{out}}").to("mock:instead");
                        from("{{in}}").routeId("{{id}}").to("{{out}}");
                    }
                }
                """, "yaml");
        assertThat(yaml).contains("{{retries}}", "{{failed}}", "{{in}}", "{{id}}", "{{out}}");
    }

    @Test
    void theRestConfigurationIsKept() throws Exception {
        // CAMEL-28995
        String java = """
                public class Api extends org.apache.camel.builder.RouteBuilder {
                    @Override
                    public void configure() {
                        restConfiguration().component("platform-http").port(8081).apiProperty("api.title", "Hello API");
                        rest("/api").get("/hello").to("direct:hello");
                        routeTemplate("tick").from("timer:tick").log("tick");
                        from("direct:hello").routeId("hello").log("hello");
                    }
                }
                """;
        assertThat(transform("Api.java", java, "yaml")).containsSubsequence("- restConfiguration:",
                "component: platform-http", "port: 8081", "key: api.title", "- rest:", "- routeTemplate:", "- route:");
        assertThat(transform("Api.java", java, "xml")).containsSubsequence(
                "<restConfiguration component=\"platform-http\" port=\"8081\">", "api.title", "<rest ", "<routeTemplate ",
                "<route id=\"hello\">");
    }

    @Test
    void aFileWithOnlyTheRestConfiguration() throws Exception {
        assertThat(transform("Settings.java", """
                public class Settings extends org.apache.camel.builder.RouteBuilder {
                    @Override
                    public void configure() {
                        restConfiguration().component("platform-http");
                    }
                }
                """, "yaml")).isEqualTo("""
                - restConfiguration:
                    component: platform-http
                """);
    }

    @Test
    void whatWasNotReadIsSaid() throws Exception {
        Path source = Files.writeString(dir.resolve("Sub.java"), """
                public class Sub extends BaseRoutes {
                    @Override
                    public void configure() throws Exception {
                        super.configure();
                        from("direct:a").to("mock:b");
                    }
                }
                """);
        TransformJavaRoutes.Result result
                = TransformJavaRoutes.transform(List.of(source.toString()), "yaml", dir.resolve("out.yaml").toString(), true);
        assertThat(result.transformed()).as(result.reason()).isTrue();
        assertThat(result.notes()).anyMatch(n -> n.contains("Sub.java:4") && n.contains("super.configure()"));

        source = Files.writeString(dir.resolve("Orders.java"), ORDERS);
        result = TransformJavaRoutes.transform(List.of(source.toString()), "yaml", dir.resolve("o.yaml").toString(), true);
        assertThat(result.notes()).isEmpty();
    }

    private String transform(String fileName, String java, String format) throws Exception {
        Path source = Files.writeString(dir.resolve(fileName), java);
        Path out = dir.resolve("out." + format);
        TransformJavaRoutes.Result result
                = TransformJavaRoutes.transform(List.of(source.toString()), format, out.toString(), true);
        assertThat(result.transformed()).as(result.reason()).isTrue();
        return Files.readString(out);
    }
}
