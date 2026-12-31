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

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Converting a route file between YAML, XML and Java without running it (CAMEL-25254).
 */
class RouteDslConverterTest {

    private static final String XML = """
            <routes xmlns="http://camel.apache.org/schema/xml-io">
                <!-- orders -->
                <route id="orders">
                    <from uri="kafka:orders"/>
                    <choice>
                        <when>
                            <simple>${header.priority} == 'high'</simple>
                            <log message="Urgent ${body}" loggingLevel="WARN"/>
                        </when>
                        <otherwise>
                            <to uri="direct:normal"/>
                        </otherwise>
                    </choice>
                </route>
            </routes>
            """;

    private static final String YAML = """
            - beans:
                - name: orderService
                  type: com.foo.OrderService
                  properties:
                    currency: EUR
            - route:
                id: orders
                from:
                  uri: kafka:orders
                  steps:
                    - split:
                        simple: "${body}"
                        steps:
                          - to: direct:item
            """;

    private static RouteDslConverter.Result convert(String name, String content, String format) {
        return RouteDslConverter.convert(name, content, format, Map.of());
    }

    @Test
    void xmlToYaml() {
        RouteDslConverter.Result r = convert("orders.camel.xml", XML, "yaml");
        assertThat(r.converted()).isTrue();
        assertThat(r.fileName()).isEqualTo("orders.camel.yaml");
        assertThat(r.content()).contains("- route:", "id: orders", "uri: kafka:orders", "loggingLevel: WARN");
        assertThat(r.notes()).containsExactly("The comments of orders.camel.xml are not carried over");
    }

    @Test
    void xmlToAJavaClass() {
        RouteDslConverter.Result r = convert("orders.camel.xml", XML, "java");
        assertThat(r.converted()).isTrue();
        assertThat(r.fileName()).isEqualTo("Orders.java");
        assertThat(r.content()).contains("import org.apache.camel.LoggingLevel;",
                "import org.apache.camel.builder.RouteBuilder;", "public class Orders extends RouteBuilder {",
                "public void configure() throws Exception {", "from(\"kafka:orders\")",
                ".log(LoggingLevel.WARN, \"Urgent ${body}\")");
        // the converted class reads back to the same routes: no difference noted
        assertThat(r.notes()).noneMatch(n -> n.startsWith("Check the converted"));
    }

    @Test
    void yamlBeansAreConvertedWithoutCreatingThem() {
        // com.foo.OrderService does not exist: the YAML DSL would fail creating it, the converter reads it as data
        RouteDslConverter.Result r = convert("orders.camel.yaml", YAML, "xml");
        assertThat(r.converted()).isTrue();
        assertThat(r.content()).contains("<bean name=\"orderService\" type=\"com.foo.OrderService\">",
                "<property key=\"currency\" value=\"EUR\"/>", "<split>", "<simple>${body}</simple>");

        // Java has no beans in its routes: said, not dropped silently
        r = convert("orders.camel.yaml", YAML, "java");
        assertThat(r.converted()).isTrue();
        assertThat(r.notes()).anyMatch(n -> n.contains("beans of orders.camel.yaml are not carried over"));
    }

    @Test
    void javaToYamlWithoutRunningIt() {
        String java = """
                import org.apache.camel.builder.RouteBuilder;

                public class OrderRoute extends RouteBuilder {
                    @Override
                    public void configure() {
                        from("timer:tick").routeId("tick")
                            .setBody(simple("Hello ${date:now}"))
                            .to("log:out");
                    }
                }
                """;
        RouteDslConverter.Result r = convert("OrderRoute.java", java, "yaml");
        assertThat(r.converted()).isTrue();
        assertThat(r.fileName()).isEqualTo("OrderRoute.camel.yaml");
        assertThat(r.content()).contains("id: tick", "uri: timer:tick", "Hello ${date:now}");
    }

    @Test
    void theErrorHandlingOfARouteBuilderIsConverted() {
        // CAMEL-28953: only the routes were converted
        String java = """
                import org.apache.camel.builder.RouteBuilder;

                public class All extends RouteBuilder {
                    @Override
                    public void configure() {
                        errorHandler(deadLetterChannel("mock:dead").maximumRedeliveries(2));
                        onException(IllegalArgumentException.class).handled(true).to("mock:iae");
                        interceptSendToEndpoint("mock:c").to("mock:instead");

                        from("direct:a").routeId("a").to("mock:b");
                    }
                }
                """;
        for (String format : List.of("yaml", "xml")) {
            RouteDslConverter.Result r = convert("All.java", java, format);
            assertThat(r.converted()).as(r.refused()).isTrue();
            assertThat(r.content()).contains("onException", "java.lang.IllegalArgumentException", "mock:iae",
                    "deadLetterChannel", "mock:dead", "interceptSendToEndpoint", "mock:instead");
            // reads back to the same routes
            assertThat(r.notes()).as(format).isEmpty();
        }
    }

    @Test
    void theTopLevelErrorHandlerOfYamlIsConverted() {
        String yaml = """
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: mock:dead
                - route:
                    id: a
                    from:
                      uri: direct:a
                      steps:
                        - to:
                            uri: mock:b
                """;
        assertThat(convert("g.camel.yaml", yaml, "xml").content()).contains("<deadLetterChannel deadLetterUri=\"mock:dead\"");
        assertThat(convert("g.camel.yaml", yaml, "java").content()).contains(".errorHandler(deadLetterChannel(\"mock:dead\")");
    }

    @Test
    void whatCannotBeConvertedIsRefusedWithAReason() {
        String processor = """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick").process(e -> e.getIn().setBody("x")).to("log:out");
                    }
                }
                """;
        assertThat(convert("MyRoute.java", processor, "yaml").refused()).contains("cannot be converted without running it");

        String predicate = """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick").filter(header("x").isEqualTo("y")).to("log:out");
                    }
                }
                """;
        assertThat(convert("MyRoute.java", predicate, "xml").refused()).contains("write it with simple first");

        assertThat(convert("orders.camel.xml", XML, "xml").refused()).contains("is xml already");
        assertThat(convert("notes.txt", "x", "yaml").refused()).contains("no YAML, XML or Java route file");
    }

    @Test
    void semanticDeclarationsAreNotLostWithoutAWord() {
        String yaml = """
                - semantic:
                    question:
                      urgent:
                        type: boolean
                        instructions: Urgent?
                - route:
                    from:
                      uri: direct:input
                      steps:
                        - log: Hello
                """;
        assertThat(convert("semantic.camel.yaml", yaml, "xml").refused()).contains("semantic declarations");

        String java = """
                import org.apache.camel.builder.RouteBuilder;
                import static org.apache.camel.semantic.SemanticEvaluationsBuilder.semanticEvaluations;
                public class SemanticRoute extends RouteBuilder {
                    public void configure() {
                        semanticEvaluations(this).evaluation("urgent").expert("decisions").type("boolean").register();
                        from("direct:input").log("Hello");
                    }
                }
                """;
        // refused for the same reason as in YAML, not dropped
        assertThat(convert("SemanticRoute.java", java, "yaml").refused()).contains("semantic declarations");
    }

    @Test
    void theJavaClassImportsWhatItsRoutesUse() {
        String routes = """
                from("direct:a")
                    .setBody(expression().xpath("/t:ticket").namespaces(Map.of("t", "urn:tickets")).end())
                    .log(LoggingLevel.WARN, "${body}");
                """;
        assertThat(RouteDslConverter.javaClass("Tickets", routes)).contains("import java.util.Map;",
                "import org.apache.camel.LoggingLevel;", "import org.apache.camel.builder.RouteBuilder;")
                .doesNotContain("ExchangePattern");
    }

    @Test
    void namesOfTheConvertedFiles() {
        assertThat(RouteDslConverter.targetName("orders.camel.yaml", "xml")).isEqualTo("orders.camel.xml");
        assertThat(RouteDslConverter.targetName("my-routes.xml", "yaml")).isEqualTo("my-routes.camel.yaml");
        assertThat(RouteDslConverter.targetName("my-routes.camel.xml", "java")).isEqualTo("MyRoutes.java");
        assertThat(RouteDslConverter.targetName("OrderRoute.java", "yaml")).isEqualTo("OrderRoute.camel.yaml");
        assertThat(RouteDslConverter.javaClassName("1st")).isEqualTo("Route1st");
    }

    @Test
    void theFirstDifferenceOfTwoDumps() {
        assertThat(RouteDslConverter.firstDifference("<a/>\n<b/>", "<a/>\n  <b/>")).isNull();
        assertThat(RouteDslConverter.firstDifference("<a/>\n<b/>", "<a/>\n<c/>")).isEqualTo("expected <b/> but found <c/>");
        // bean definitions go, the bean EIP of a route stays
        String xml = """
                <bean name="x" type="Foo">
                    <properties>
                        <property key="a" value="b"/>
                    </properties>
                </bean>
                <route>
                    <bean ref="x"/>
                </route>
                """;
        assertThat(RouteDslConverter.withoutBeans(xml)).doesNotContain("Foo", "property").contains("<bean ref=\"x\"/>");
    }

    @Test
    void everythingBesideTheRoutesIsKept() {
        String yaml = """
                - restConfiguration:
                    component: platform-http
                    port: "{{api.port}}"
                    bindingMode: json
                    inlineRoutes: true
                    apiProperty:
                      - key: api.title
                        value: Hello API
                    corsHeaders:
                      - key: Access-Control-Allow-Origin
                        value: "*"
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: direct:dead
                - routeTemplate:
                    id: tick
                    parameters:
                      - name: name
                    from:
                      uri: "timer:{{name}}"
                      steps:
                        - log: tick
                - rest:
                    path: /api
                    get:
                      - path: /hello
                        to: direct:hello
                - route:
                    id: hello
                    from:
                      uri: direct:hello
                      steps:
                        - log: Hello Camel
                    """;
        RouteDslConverter.Result java = convert("api.camel.yaml", yaml, "java");
        assertThat(java.refused()).isNull();
        assertThat(java.notes()).isEmpty();
        assertThat(java.content()).containsSubsequence("restConfiguration()", ".port(\"{{api.port}}\")",
                ".apiProperty(\"api.title\", \"Hello API\")",
                ".corsHeaderProperty(\"Access-Control-Allow-Origin\", \"*\");\n\n",
                "rest(\"/api\")", ".to(\"direct:hello\");\n\n", "routeTemplate(\"tick\")", "deadLetterChannel(\"direct:dead\")",
                ".log(\"tick\");\n\n",
                // the route that the rest calls was left out (CAMEL-28995)
                "from(\"direct:hello\")", "deadLetterChannel(\"direct:dead\")");

        RouteDslConverter.Result xml = convert("Api.java", java.content(), "xml");
        assertThat(xml.refused()).isNull();
        assertThat(xml.content()).contains("<restConfiguration ", "port=\"{{api.port}}\"", "<route id=\"hello\">");
        assertThat(convert("api.camel.yaml", yaml, "xml").content()).isEqualTo(xml.content());
        assertThat(convert("api.camel.xml", xml.content(), "java").content())
                .isEqualTo(java.content());
        assertThat(convert("api.camel.xml", xml.content(), "yaml").content()).contains("- restConfiguration:", "- rest:",
                "- routeTemplate:", "- route:");
    }

    @Test
    void transformersAndValidatorsAreNotCreated() {
        // the classes do not exist: the converter has only the file, not the project
        String yaml = """
                - transformers:
                    customTransformer:
                      className: com.foo.OrderTransformer
                      fromType: json
                      toType: order
                - validators:
                    customValidator:
                      className: com.foo.OrderValidator
                      type: order
                - route:
                    inputType:
                      urn: order
                    from:
                      uri: direct:a
                      steps:
                        - to:
                            uri: direct:b
                """;
        for (String format : List.of("java", "xml")) {
            RouteDslConverter.Result r = convert("a.camel.yaml", yaml, format);
            assertThat(r.converted()).isTrue();
            assertThat(r.notes()).anyMatch(
                    n -> n.contains("Not carried over") && n.endsWith(": transformers, validators"));
        }

        RouteDslConverter.Result r = convert("a.camel.xml", """
                <camel>
                  <transformers>
                    <customTransformer className="com.foo.OrderTransformer" fromType="json" toType="order"/>
                  </transformers>
                  <route>
                    <inputType urn="order"/>
                    <from uri="direct:a"/>
                    <to uri="direct:b"/>
                  </route>
                </camel>
                """, "yaml");
        assertThat(r.converted()).isTrue();
        assertThat(r.notes()).anyMatch(n -> n.contains("Not carried over") && n.endsWith(": transformers"));
    }

    @Test
    void whatIsNotKeptIsSaid() {
        String route = """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - log: a
                """;
        assertThat(convert("a.camel.yaml", """
                - validators:
                    endpointValidator:
                      uri: direct:x
                      type: a
                """ + route, "java").notes()).anyMatch(n -> n.contains("Not carried over") && n.endsWith(": validators"));
        assertThat(convert("a.camel.yaml", route, "java").notes()).isEmpty();
        // only an element is, not a comment about it
        assertThat(RouteDslConverter.notCarriedOver("a.camel.xml", "<camel><!-- <templatedRoute> --><route/></camel>"))
                .isEmpty();
        assertThat(RouteDslConverter.notCarriedOver("a.camel.xml", "<camel><sslContextParameters id=\"x\"/></camel>"))
                .singleElement().asString().contains("sslContextParameters");
    }
}
