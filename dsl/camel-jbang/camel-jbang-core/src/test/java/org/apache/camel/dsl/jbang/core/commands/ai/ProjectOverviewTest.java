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

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.assist.ProjectRoutes;
import org.apache.camel.dsl.jbang.assist.ProjectRoutes.Route;
import org.apache.camel.dsl.jbang.core.commands.ai.ProjectOverview.Finding;
import org.apache.camel.dsl.jbang.core.commands.ai.ProjectOverview.Link;
import org.apache.camel.dsl.jbang.core.commands.ai.ProjectOverview.Overview;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The source-level project overview (CAMEL-25143): routes read from YAML, XML and Java without starting Camel, and how
 * they connect.
 */
class ProjectOverviewTest {

    static final CamelCatalog CATALOG = new DefaultCamelCatalog();

    static final String INTAKE = """
            - rest:
                path: /api
                post:
                  - path: /orders
                    to: direct:intake
            - route:
                id: intake
                description: Accepts new orders over HTTP
                from:
                  uri: direct:intake
                  steps:
                    - to:
                        uri: kafka:orders?brokers=localhost:9092&saslJaasConfig=secret
                    - wireTap:
                        uri: seda:audit
            - route:
                id: audit
                from:
                  uri: seda:audit
                  steps:
                    - to: log:audit
            """;

    static final String PROCESSING = """
            - route:
                id: process-order
                group: orders
                from:
                  uri: kafka
                  parameters:
                    topic: orders
                  steps:
                    - choice:
                        when:
                          - simple: "${header.priority} == 'high'"
                            steps:
                              - to: direct:urgent
                        otherwise:
                          steps:
                            - to:
                                uri: sql:insert into orders values (:#${body})
                    - toD: "http://inventory/${header.sku}"
            - route:
                id: nightly
                from:
                  uri: timer:nightly
                  parameters:
                    period: 86400000
                  steps:
                    - to: direct:report
            """;

    static final String URGENT_XML = """
            <routes xmlns="http://camel.apache.org/schema/xml-io">
              <route id="urgent">
                <from uri="direct:urgent"/>
                <to uri="openai:chat-completion?apiKey=abc"/>
                <to uri="direct:intake"/>
              </route>
            </routes>
            """;

    static final String REPORT_JAVA = """
            import org.apache.camel.builder.RouteBuilder;

            public class Report extends RouteBuilder {
                @Override
                public void configure() {
                    // from("direct:ignored") is a comment
                    from("direct:report").routeId("report")
                        .to("file:reports")
                        .to("direct:nowhere");
                }
            }
            """;

    static Map<String, String> sources() {
        Map<String, String> sources = new TreeMap<>();
        sources.put("intake.camel.yaml", INTAKE);
        sources.put("processing.camel.yaml", PROCESSING);
        sources.put("urgent.camel.xml", URGENT_XML);
        sources.put("Report.java", REPORT_JAVA);
        return sources;
    }

    static Overview overview() {
        return ProjectOverview.analyze(Path.of("orders-app"), sources(), CATALOG);
    }

    @Test
    void readsRoutesOfEveryDsl() {
        Overview o = overview();
        assertThat(o.flows()).extracting(Route::key)
                .containsExactlyInAnyOrder("intake", "audit", "process-order", "nightly", "urgent", "report");

        Route process = o.route("process-order");
        assertThat(process.group()).isEqualTo("orders");
        // Kaoto style: the topic comes from the parameters
        assertThat(process.from().uri()).isEqualTo("kafka:orders");
        assertThat(process.produces()).extracting(ProjectRoutes.Endpoint::uri)
                .contains("direct:urgent", "sql:insert into orders values (:#${body})");
        // toD with ${...} is dynamic, a ${...} inside a plain to is component syntax
        assertThat(process.produces()).filteredOn(ProjectRoutes.Endpoint::dynamic).hasSize(1);

        Route report = o.route("report");
        assertThat(report.format()).isEqualTo("java");
        // read into the model by the Java DSL parser: exact, not a guess
        assertThat(report.heuristic()).isFalse();
        assertThat(report.produces()).extracting(ProjectRoutes.Endpoint::uri).containsExactly("file:reports",
                "direct:nowhere");

        assertThat(o.route("intake").description()).isEqualTo("Accepts new orders over HTTP");
        assertThat(o.route("intake").line()).isEqualTo(6);
    }

    @Test
    void theSystemOfADynamicAddressInEveryDsl() {
        // CAMEL-29093: the system is known although its path is made for each message
        Overview o = ProjectOverview.analyze(Path.of("orders-app"), Map.of(
                "a.camel.yaml", """
                        - route:
                            id: yaml
                            from:
                              uri: direct:yaml
                              steps:
                                - enrich:
                                    simple: http:stock/${header.id}?throwExceptionOnFailure=false
                                - toD: http:payment/${header.id}
                                - pollEnrich:
                                    expression:
                                      simple:
                                        expression: sftp:bank/${body?.country}?delete=true
                                - enrich:
                                    simple: direct:price
                                - toD: ${header.target}
                                - enrich:
                                    header: target
                        - route:
                            id: price
                            from:
                              uri: direct:price
                              steps:
                                - log: price
                        """,
                "b.camel.xml", """
                        <routes xmlns="http://camel.apache.org/schema/xml-io">
                          <route id="xml">
                            <from uri="direct:xml"/>
                            <enrich><simple>http:stock/${header.id}</simple></enrich>
                            <pollEnrich><simple>sftp:bank/${header.country}</simple></pollEnrich>
                          </route>
                        </routes>
                        """,
                "C.java", """
                        import org.apache.camel.builder.RouteBuilder;

                        public class C extends RouteBuilder {
                            @Override
                            public void configure() {
                                from("direct:java").routeId("java")
                                    .enrich().simple("http:stock/${header.id}")
                                    .pollEnrich().simple("sftp:bank/${header.country}").timeout(1000);
                            }
                        }
                        """), CATALOG);

        assertThat(o.systems()).extracting(s -> s.route() + " " + s.direction() + " " + s.uri())
                .containsExactlyInAnyOrder(
                        "yaml out http:stock/${header.id}", "yaml out http:payment/${header.id}",
                        "yaml in sftp:bank/${body?.country}",
                        "xml out http:stock/${header.id}", "xml in sftp:bank/${header.country}",
                        "java out http:stock/${header.id}", "java in sftp:bank/${header.country}");
        assertThat(o.links()).extracting(l -> l.from() + "->" + l.to()).containsExactly("yaml->price");
    }

    @Test
    void switchDestinationsInEveryDsl() {
        // CAMEL-25193: the cases and the fallback of a switch are what the route sends to
        Map<String, String> sources = Map.of(
                "tickets.camel.yaml", """
                        - route:
                            id: yaml-tickets
                            from:
                              uri: direct:yaml
                              steps:
                                - switch:
                                    selector:
                                      header:
                                        expression: department
                                    case:
                                      - value: billing
                                        uri: direct:billing
                                    otherwise:
                                      uri: direct:review
                        """,
                "tickets.xml", """
                        <routes xmlns="http://camel.apache.org/schema/xml-io">
                          <route id="xml-tickets">
                            <from uri="direct:xml"/>
                            <switch>
                              <selector><header>department</header></selector>
                              <case value="billing" uri="direct:billing"/>
                              <otherwise uri="direct:review"/>
                            </switch>
                          </route>
                        </routes>
                        """,
                "Tickets.java", """
                        public class Tickets extends RouteBuilder {
                            public void configure() {
                                from("direct:java").routeId("java-tickets")
                                    .doSwitch(header("department"))
                                        .doCase("billing", "direct:billing")
                                        .otherwise("direct:review")
                                    .end();
                            }
                        }
                        """,
                "handlers.camel.yaml", """
                        - route:
                            id: billing
                            from:
                              uri: direct:billing
                              steps:
                                - to:
                                    uri: log:billing
                        """);
        Overview o = ProjectOverview.analyze(Path.of("tickets"), sources, CATALOG);
        for (String id : List.of("yaml-tickets", "xml-tickets", "java-tickets")) {
            assertThat(o.route(id).produces()).as(id).extracting(ProjectRoutes.Endpoint::uri)
                    .containsExactly("direct:billing", "direct:review");
            assertThat(o.links()).as(id).contains(new Link(id, "billing", "direct:billing", "call"));
        }
    }

    @Test
    void aWireTapHandsOffInEveryDsl() {
        // a wireTap sends a copy on another thread: the route does not wait for the tapped one, nor get its failures
        Map<String, String> sources = Map.of(
                "orders.camel.yaml", """
                        - route:
                            id: yaml-orders
                            from:
                              uri: direct:yaml
                              steps:
                                - wireTap:
                                    uri: direct:audit
                        """,
                "orders.xml", """
                        <routes xmlns="http://camel.apache.org/schema/xml-io">
                          <route id="xml-orders">
                            <from uri="direct:xml"/>
                            <wireTap uri="direct:audit"/>
                          </route>
                        </routes>
                        """,
                "Orders.java", """
                        public class Orders extends RouteBuilder {
                            public void configure() {
                                from("direct:java").routeId("java-orders")
                                    .wireTap("direct:audit");
                            }
                        }
                        """,
                "both.camel.yaml", """
                        - route:
                            id: tapped-and-called
                            from:
                              uri: direct:both
                              steps:
                                - wireTap:
                                    uri: direct:audit
                                - to:
                                    uri: direct:audit
                        """,
                "audit.camel.yaml", """
                        - route:
                            id: audit
                            from:
                              uri: direct:audit
                              steps:
                                - to:
                                    uri: log:audit
                        """);
        Overview o = ProjectOverview.analyze(Path.of("orders"), sources, CATALOG);
        for (String id : List.of("yaml-orders", "xml-orders", "java-orders")) {
            assertThat(o.route(id).produces()).as(id).singleElement()
                    .satisfies(e -> assertThat(e.tapped()).isTrue());
            assertThat(o.links()).as(id).contains(new Link(id, "audit", "direct:audit", "async"));
        }
        // a route that also calls it waits for it
        assertThat(o.links()).contains(new Link("tapped-and-called", "audit", "direct:audit", "call"))
                .doesNotContain(new Link("tapped-and-called", "audit", "direct:audit", "async"));
    }

    @Test
    void aWireTapInAnXmlErrorHandlerHandsOff() {
        String xml = """
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                  <onException>
                    <exception>java.lang.Exception</exception>
                    <wireTap uri="direct:alert"/>
                    <to uri="direct:parking"/>
                  </onException>
                  <route id="orders">
                    <from uri="direct:orders"/>
                    <to uri="log:orders"/>
                  </route>
                </routes>
                """;
        Overview o = ProjectOverview.analyze(Path.of("orders"), Map.of("orders.xml", xml), CATALOG);
        Route handler = o.routes().stream().filter(r -> "errorHandler".equals(r.kind())).findFirst().orElseThrow();
        assertThat(handler.produces()).allSatisfy(e -> assertThat(e.onError()).isTrue());
        assertThat(handler.produces()).filteredOn(ProjectRoutes.Endpoint::tapped)
                .extracting(ProjectRoutes.Endpoint::uri).containsExactly("direct:alert");
    }

    @Test
    void linksRoutesOverSharedEndpoints() {
        List<Link> links = overview().links();
        assertThat(links).contains(
                new Link("POST /api/orders", "intake", "direct:intake", "call"),
                new Link("intake", "audit", "seda:audit", "async"),
                new Link("intake", "process-order", "kafka:orders", "event"),
                new Link("process-order", "urgent", "direct:urgent", "call"),
                new Link("urgent", "intake", "direct:intake", "call"),
                new Link("nightly", "report", "direct:report", "call"));
    }

    @Test
    void entryPointsAndSystems() {
        Overview o = overview();
        assertThat(o.entryPoints()).extracting(ProjectOverview.EntryPoint::label)
                .contains("POST /api/orders", "timer:nightly (period=86400000)");
        // the catalog says which components are remote: a timer is not, the work starts inside the integration
        assertThat(o.entryPoints()).filteredOn(ProjectOverview::isInternal)
                .extracting(ProjectOverview.EntryPoint::route).containsExactly("nightly");
        assertThat(o.systems()).extracting(ProjectOverview.SystemUse::category)
                .contains("messaging", "database", "ai", "file");
        // the query is never kept: it may carry credentials
        assertThat(o.systems()).extracting(ProjectOverview.SystemUse::uri)
                .contains("kafka:orders", "openai:chat-completion")
                .noneMatch(u -> u.contains("secret") || u.contains("abc"));
    }

    @Test
    void findings() {
        List<Finding> findings = overview().findings();
        assertThat(findings).extracting(Finding::kind)
                .contains("missing-route", "no-description", "pass-through")
                .doesNotContain("java-dsl");
        assertThat(findings).filteredOn(f -> "missing-route".equals(f.kind())).extracting(Finding::message)
                .containsExactly("report sends to direct:nowhere but no route in the project consumes from it");
        // process-order -> urgent -> intake calls back, but intake reaches process-order over kafka: not a call cycle
        assertThat(findings).filteredOn(f -> "cycle".equals(f.kind())).isEmpty();
        assertThat(findings).filteredOn(f -> "pass-through".equals(f.kind())).extracting(Finding::route)
                .containsExactly("nightly");
    }

    @Test
    void cycleOverCalls() {
        List<Link> links = List.of(new Link("a", "b", "direct:b", "call"), new Link("b", "a", "direct:a", "call"),
                new Link("b", "c", "kafka:c", "event"));
        assertThat(ProjectOverview.cycles(links)).containsExactly(List.of("a", "b", "a"));
    }

    @Test
    void fingerprintFollowsTheSources() {
        Map<String, String> sources = sources();
        String before = ProjectOverview.fingerprint(sources);
        assertThat(ProjectOverview.fingerprint(sources())).isEqualTo(before);
        sources.put("intake.camel.yaml", INTAKE.replace("seda:audit", "seda:audit2"));
        assertThat(ProjectOverview.fingerprint(sources)).isNotEqualTo(before);
        sources.put("intake.camel.yaml", INTAKE.replace("\n", "\r\n"));
        assertThat(ProjectOverview.fingerprint(sources)).isEqualTo(before);
    }

    @Test
    void jsonMarksAiContent() {
        Overview o = overview();
        IntegrationSummary.Summary summary = new IntegrationSummary.Summary(
                o.fingerprint(), "llama3.2", "2026-09-29",
                "Takes orders.", List.of(), Map.of("audit", "Keeps an audit trail of orders."));
        JsonObject json = ProjectOverview.toJson(o, summary);
        String text = json.toJson();
        assertThat(text).contains("\"aiDescription\":\"Keeps an audit trail of orders.\"", "\"aiOverview\"",
                "\"upToDate\":true")
                // the source description wins and is not marked
                .contains("\"description\":\"Accepts new orders over HTTP\"");
    }

    @Test
    void unreadableFilesAreSkipped() {
        Overview o = ProjectOverview.analyze(Path.of("x"), Map.of("broken.camel.yaml", "- route: [unclosed",
                "broken.xml", "<routes><route id=\"a\">"), CATALOG);
        assertThat(o.routes()).isEmpty();
    }

    @Test
    void xmlDoctypeIsRefused() {
        String xxe = """
                <?xml version="1.0"?>
                <!DOCTYPE routes [<!ENTITY x SYSTEM "file:///etc/passwd">]>
                <routes><route id="a"><from uri="direct:&x;"/></route></routes>
                """;
        assertThat(ProjectRoutes.parse("evil.xml", xxe, CATALOG)).isEmpty();
    }

    @Test
    void javaRoutesReadIntoTheModel() {
        String java = """
                import org.apache.camel.builder.endpoint.EndpointRouteBuilder;

                public class Shipping extends EndpointRouteBuilder {
                    private static final String TOPIC = "orders";

                    @Override
                    public void configure() {
                        errorHandler(deadLetterChannel("seda:dead"));

                        from(kafka(TOPIC).groupId("shipping")).routeId("ship")
                            .choice()
                                .when(simple("${header.express}"))
                                    .to(direct("express"))
                                .otherwise()
                                    .to("seda:standard")
                            .end()
                            .doTry()
                                .to(http("carrier/api").httpMethod("POST"))
                            .doCatch(Exception.class)
                                .to("direct:retry")
                            .end()
                            .process(exchange -> exchange.getIn().setHeader("x", 1))
                            .to(labelUri());

                        from(scheduler("tick").delay(5000).schedulerProperties("foo", "bar")).routeId("tick")
                            .log("tick");
                    }
                }
                """;
        Overview o = ProjectOverview.analyze(Path.of("shop"), Map.of("Shipping.java", java), CATALOG);
        Route ship = o.route("ship");
        // a constant, the endpoint DSL, nesting in choice and doTry, and the error path are all seen
        assertThat(ship.from().uri()).isEqualTo("kafka:orders");
        assertThat(ship.produces()).extracting(ProjectRoutes.Endpoint::uri)
                .contains("direct:express", "seda:standard", "http:carrier/api", "direct:retry");
        assertThat(ship.produces()).filteredOn(ProjectRoutes.Endpoint::onError)
                .extracting(ProjectRoutes.Endpoint::uri).containsExactly("direct:retry");
        // the lambda and the helper method are only known at runtime
        assertThat(ship.heuristic()).isTrue();
        assertThat(o.findings()).extracting(Finding::kind).contains("java-dsl");

        Route tick = o.route("tick");
        assertThat(tick.heuristic()).as("the catalog knows the scheduler prefix").isFalse();
        assertThat(tick.from().uri()).isEqualTo("scheduler:tick");
        assertThat(tick.logOnly()).isTrue();
        assertThat(o.routes()).extracting(Route::kind).contains("errorHandler");
    }

    /** A header constant of a component, and a constant of another file of the project, are known. */
    @Test
    void constantsOfOtherClasses() {
        String routes = """
                package com.acme;

                import org.apache.camel.component.kafka.KafkaConstants;

                public class Routes extends RouteBuilder {
                    public void configure() {
                        from("seda:" + Names.QUEUE).routeId("in")
                            .setHeader(KafkaConstants.KEY, constant("x"))
                            .to("kafka:" + Names.TOPIC);
                    }
                }
                """;
        String names = """
                package com.acme;

                public final class Names {
                    public static final String QUEUE = "orders";
                    public static final String TOPIC = QUEUE + ".events";
                }
                """;
        Overview o = ProjectOverview.analyze(Path.of("shop"), Map.of("Routes.java", routes, "Names.java", names), CATALOG);
        Route in = o.route("in");
        assertThat(in.from().uri()).isEqualTo("seda:orders");
        assertThat(in.produces()).extracting(ProjectRoutes.Endpoint::uri).containsExactly("kafka:orders.events");
        assertThat(in.heuristic()).as("the header constant comes from the catalog").isFalse();
    }
}
