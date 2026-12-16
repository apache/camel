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
import java.util.Map;

import org.apache.camel.dsl.jbang.core.commands.ai.IntegrationSummary.AiContent;
import org.apache.camel.dsl.jbang.core.commands.ai.IntegrationSummary.Capability;
import org.apache.camel.dsl.jbang.core.commands.ai.IntegrationSummary.Summary;
import org.apache.camel.dsl.jbang.core.commands.ai.ProjectOverview.Overview;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The integration summary file (CAMEL-25143): AI content fenced and marked apart from the facts, read back by tools,
 * and the model's answer parsed tolerantly.
 */
class IntegrationSummaryTest {

    private static final String ANSWER = """
            Here is the summary.

            **OVERVIEW:**
            The project takes orders over HTTP and processes them
            through Kafka.

            ## Capabilities
            1. **Order intake**: intake, audit | Accepts and records new orders.
            2. Processing: `process-order`, urgent, made-up | Routes orders by priority.

            DESCRIPTIONS:
            - `audit`: Writes each order to the audit log.
            - intake: Should be dropped, intake has a description.
            - made-up: Should be dropped, no such route.
            - nightly: Starts the nightly report.
            """;

    private static final String TICKETS = """
            - route:
                id: tickets
                from:
                  uri: direct:tickets
                  steps:
                    - choice:
                        when:
                          - simple: "${header.department} == 'billing'"
                            steps:
                              - to:
                                  uri: direct:billing
                        otherwise:
                          steps:
                            - to:
                                uri: direct:review
            """;

    private static final String ORDERS = """
            public class Orders extends RouteBuilder {
                public void configure() {
                    from("direct:orders")
                        .filter(simple("${body.amount} > 1000"))
                            .to("direct:approval");
                }
            }
            """;

    private static Overview stepsOverview(String tickets) {
        return ProjectOverview.analyze(
                Path.of("helpdesk"), Map.of("tickets.camel.yaml", tickets, "src/main/java/Orders.java", ORDERS),
                ProjectOverviewTest.CATALOG);
    }

    @Test
    void stepLabels() {
        // CAMEL-25161: the decision points of the routes get a label and why, by route and path
        Overview o = stepsOverview(TICKETS);
        String prompt = IntegrationSummary.userPrompt(o, Map.of());
        assertThat(prompt).contains("tickets / choice[1]/when[1]: when, simple: ${header.department} == 'billing'")
                .contains("src/main/java/Orders.java:3 / filter[1]: filter, simple: ${body.amount} > 1000");

        AiContent ai = IntegrationSummary.parseAnswer("""
                STEPS:
                - tickets / choice[1]: Route by department | Tickets go to the team that owns them.
                - **tickets / choice[1]/when[1]**: Billing tickets | The billing team handles invoices.
                - Orders.java:3 / filter[1]: Large orders | Orders over 1000 need an approval.
                - tickets / choice[9]: Not a step | Dropped.
                - nosuch / choice[1]: Not a route | Dropped.
                """, o);
        assertThat(ai.steps()).extracting(IntegrationSummary.StepLabel::path)
                .containsExactly("choice[1]", "choice[1]/when[1]", "filter[1]");
        assertThat(ai.steps().get(1).label()).isEqualTo("Billing tickets");
        assertThat(ai.steps().get(1).why()).isEqualTo("The billing team handles invoices.");
        assertThat(ai.steps().get(2).route()).isEqualTo("src/main/java/Orders.java:3");

        String md = IntegrationSummary.render(o, ai, o.fingerprint(), "test-model", "2026-09-30");
        assertThat(md).contains("## Steps " + IntegrationSummary.AI_MARK)
                .contains("- `tickets` `choice[1]/when[1]`: Billing tickets | The billing team handles invoices.");
        Summary back = IntegrationSummary.parse(md);
        assertThat(back.steps()).isEqualTo(ai.steps());
        assertThat(back.step("src/main/java/Orders.java:3", "filter[1]").label()).isEqualTo("Large orders");

        // the when is gone: its label is dropped, the others stay
        Overview changed = stepsOverview("""
                - route:
                    id: tickets
                    from:
                      uri: direct:tickets
                      steps:
                        - choice:
                            otherwise:
                              steps:
                                - to:
                                    uri: direct:review
                """);
        AiContent merged = IntegrationSummary.merge(changed, back.ai(), new AiContent(null, List.of(), Map.of()));
        assertThat(merged.steps()).extracting(IntegrationSummary.StepLabel::path)
                .containsExactly("choice[1]", "filter[1]");
    }

    @Test
    void parsesTheAnswerTolerantly() {
        Overview o = ProjectOverviewTest.overview();
        AiContent ai = IntegrationSummary.parseAnswer(ANSWER, o);
        assertThat(ai.overview()).isEqualTo("The project takes orders over HTTP and processes them through Kafka.");
        assertThat(ai.capabilities()).containsExactly(
                new Capability("Order intake", List.of("intake", "audit"), "Accepts and records new orders."),
                // process-order has group orders in the source: the AI does not place it
                new Capability("Processing", List.of("urgent"), "Routes orders by priority."));
        assertThat(ai.descriptions()).containsOnly(Map.entry("audit", "Writes each order to the audit log."),
                Map.entry("nightly", "Starts the nightly report."));
    }

    @Test
    void sentencesStartingWithASectionNameStayInTheOverview() {
        AiContent ai = IntegrationSummary.parseAnswer("OVERVIEW:\nCapabilities of this project are few.\n",
                ProjectOverviewTest.overview());
        assertThat(ai.overview()).isEqualTo("Capabilities of this project are few.");
    }

    @Test
    void renderAndReadBack() {
        Overview o = ProjectOverviewTest.overview();
        AiContent ai = IntegrationSummary.parseAnswer(ANSWER, o);
        String text = IntegrationSummary.render(o, ai, o.fingerprint(), "llama3.2", "2026-09-29");

        assertThat(text).startsWith("<!-- camel-summary fingerprint=\"" + o.fingerprint()
                                    + "\" model=\"llama3.2\" date=\"2026-09-29\" -->")
                .contains("## Overview " + IntegrationSummary.AI_MARK, "## Capabilities " + IntegrationSummary.AI_MARK,
                        IntegrationSummary.AI_BEGIN, "| `audit` | `seda:audit` | " + IntegrationSummary.AI_PREFIX
                                                     + "Writes each order to the audit log. |",
                        "| `intake` | `direct:intake` | Accepts new orders over HTTP |",
                        "- HTTP: `POST /api/orders` → `intake`",
                        "- `intake` hands off to `audit` over `seda:audit`",
                        "  - Kafka `kafka:orders`, read by `process-order`, written by `intake`",
                        "## Findings")
                // facts sections are not marked as AI
                .doesNotContain("## Routes " + IntegrationSummary.AI_MARK);

        Summary back = IntegrationSummary.parse(text);
        assertThat(back.fingerprint()).isEqualTo(o.fingerprint());
        assertThat(back.model()).isEqualTo("llama3.2");
        assertThat(back.date()).isEqualTo("2026-09-29");
        assertThat(back.overview()).isEqualTo(ai.overview());
        // audit only logs: the map has it under Utility, so the AI's capability lists intake alone
        assertThat(back.capabilities()).containsExactly(
                new Capability("Order intake", List.of("intake"), "Accepts and records new orders."),
                new Capability("Processing", List.of("urgent"), "Routes orders by priority."));
        assertThat(back.descriptions()).isEqualTo(ai.descriptions());
    }

    @Test
    void errorHandlingIsNotAFlow() {
        // fail-well/error-handling: a global dead letter channel and onException to parked, and payment-provider with
        // no error handler
        String yaml = """
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: direct:parked
                - onException:
                    exception:
                      - java.lang.IllegalStateException
                    handled:
                      constant: "true"
                    steps:
                      - to:
                          uri: direct:parked
                - route:
                    id: checkout
                    from:
                      uri: file:orders
                      steps:
                        - to:
                            uri: direct:charge
                - route:
                    id: payment-provider
                    errorHandler:
                      noErrorHandler: {}
                    from:
                      uri: direct:charge
                      steps:
                        - log:
                            message: charging
                - route:
                    id: parked
                    from:
                      uri: direct:parked
                      steps:
                        - to:
                            uri: file:parked
                """;
        Overview o = ProjectOverview.analyze(
                Path.of("shop"), Map.of("error-handling.camel.yaml", yaml), ProjectOverviewTest.CATALOG);
        String md = IntegrationSummary.render(o, null, null, null, "2026-10-08");

        String flows = md.substring(md.indexOf("## Flows between routes"), md.indexOf("## Error handling"));
        assertThat(flows).contains("`checkout` calls `payment-provider`").doesNotContain("parked")
                .doesNotContain("error-handler@");
        assertThat(md).contains("## Error handling")
                .contains("- dead letter channel (global, error-handling.camel.yaml:1): failures to `parked`")
                .contains("- onException IllegalStateException (global, error-handling.camel.yaml:4): failures to `parked`")
                .contains("- no error handler in `payment-provider`: failures go back to the caller");
    }

    @Test
    void messageBodiesSayWhereTheBodyOfEachYamlRouteComesFrom() {
        String orders = """
                - rest:
                    path: /stock
                    get:
                      - path: /{sku}
                        to: direct:getStock
                - route:
                    id: get-stock
                    from:
                      uri: direct:getStock
                      steps:
                        - log: "${header.sku}"
                        - setBody:
                            constant: "{}"
                - route:
                    id: receive-order
                    errorHandler:
                      deadLetterChannel:
                        deadLetterUri: direct:dlq
                    from:
                      uri: platform-http:/orders
                      steps:
                        - to: direct:validate
                        - to: direct:audit
                - route:
                    id: validate-order
                    from:
                      uri: direct:validate
                      steps:
                        - log: "${body}"
                - route:
                    id: dlq
                    from:
                      uri: direct:dlq
                      steps:
                        - log: "${body}"
                """;
        String report = """
                - route:
                    id: nightly-report
                    from:
                      uri: timer:nightly
                      steps:
                        - to: direct:buildReport
                - route:
                    id: build-report
                    from:
                      uri: direct:buildReport
                      steps:
                        - setBody:
                            expression:
                              jsonpath:
                                expression: "$.total"
                - route:
                    id: audit
                    from:
                      uri: direct:audit
                      steps:
                        - log: "${body}"
                """;
        Overview o = ProjectOverview.analyze(
                Path.of("shop"), Map.of("orders.camel.yaml", orders, "report.camel.yaml", report),
                ProjectOverviewTest.CATALOG);
        String md = IntegrationSummary.render(o, null, null, null, "2026-11-25");

        String bodies = md.substring(md.indexOf("## Message bodies"), md.indexOf("## External systems"));
        assertThat(bodies)
                .contains("| `get-stock` | REST `GET /stock/{sku}`: **no body** | `setBody` (step 2) |")
                .contains("| `receive-order` | consumer `platform-http:/orders` |  |")
                .contains("| `validate-order` | called by `receive-order` over `direct:validate` |  |")
                .contains("| `dlq` | the failed message, from a dead letter channel of `receive-order` |  |")
                // the reply of the route it calls is the first body of the timer route
                .contains("| `nightly-report` | consumer `timer:nightly`: **no body** | `to` (step 1) |")
                .contains("| `build-report` | called by `nightly-report` over `direct:buildReport`: **no body**"
                          + " | `setBody` (step 1) |")
                .contains("| `audit` | called from another file by `receive-order` |  |");
        assertThat(md.substring(md.indexOf("## Findings")))
                .contains("- warning: route build-report: jsonpath reads the message body, and the message reaching"
                          + " this route has none - the routes that call it do not set one either");

        String json = ProjectOverview.toJson(o, null).toJson();
        assertThat(json).contains("\"bodyFrom\":{\"origin\":\"caller\",\"via\":\"direct:buildReport\","
                                  + "\"callers\":[\"nightly-report\"],\"noBody\":true,\"setBy\":\"setBody\",\"setAt\":1}")
                .contains("\"bodyFrom\":{\"origin\":\"rest\",\"via\":\"GET \\/stock\\/{sku}\",\"noBody\":true,"
                          + "\"setBy\":\"setBody\",\"setAt\":2}")
                .contains("\"bodyFrom\":{\"origin\":\"errorHandler\",\"via\":\"deadLetterChannel\","
                          + "\"callers\":[\"receive-order\"],\"noBody\":false}")
                .contains("\"kind\":\"body-never-set\"");
    }

    @Test
    void noMessageBodiesWithoutYamlRoutes() {
        String java = """
                import org.apache.camel.builder.RouteBuilder;

                public class Orders extends RouteBuilder {
                    @Override
                    public void configure() {
                        from("timer:tick").routeId("tick").to("direct:lookup");
                    }
                }
                """;
        Overview o = ProjectOverview.analyze(Path.of("shop"), Map.of("Orders.java", java), ProjectOverviewTest.CATALOG);
        assertThat(o.bodies()).isEmpty();
        assertThat(IntegrationSummary.render(o, null, null, null, "2026-11-25")).doesNotContain("## Message bodies");
    }

    @Test
    void errorHandlingNamesWhatNoRouteConsumesAndTheConsumersOfUncalledRoutes() {
        // a dead letter queue on a broker, and a route with no error handler that no route calls (CAMEL-25467)
        String yaml = """
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: kafka:dlq
                - route:
                    id: lonely
                    errorHandler:
                      noErrorHandler: {}
                    from:
                      uri: timer:lonely
                      steps:
                        - to:
                            uri: kafka:out
                """;
        Overview o = ProjectOverview.analyze(Path.of("shop"), Map.of("app.camel.yaml", yaml), ProjectOverviewTest.CATALOG);
        String md = IntegrationSummary.render(o, null, null, null, "2026-10-13");

        assertThat(md).contains("- dead letter channel (global, app.camel.yaml:1): failures to `kafka:dlq`")
                .contains("- no error handler in `lonely`, and no route calls it: failures go back to the consumer of"
                          + " `timer:lonely`")
                .doesNotContain("failures go back to the caller");
    }

    @Test
    void errorHandlingNamesTheErrorHandlerOfARoute() {
        // fail-well/error-handling: the parked route has a file and a dead letter channel of its own
        String parked = """
                - route:
                    id: parked
                    errorHandler:
                      deadLetterChannel:
                        deadLetterUri: "log:parking-failed?level=ERROR"
                    from:
                      uri: direct:parked
                      steps:
                        - to:
                            uri: file:parked
                """;
        String java = """
                import org.apache.camel.builder.RouteBuilder;

                public class Audit extends RouteBuilder {
                    public void configure() {
                        from("direct:audit").routeId("audit").errorHandler(deadLetterChannel("log:audit-failed"))
                            .to("file:audit");
                    }
                }
                """;
        Overview o = ProjectOverview.analyze(Path.of("shop"),
                Map.of("parked.camel.yaml", parked, "src/main/java/Audit.java", java), ProjectOverviewTest.CATALOG);
        String md = IntegrationSummary.render(o, null, null, null, "2026-10-14");

        assertThat(md).contains("- dead letter channel of `parked` (parked.camel.yaml:1): failures to `log:parking-failed`")
                .contains("- dead letter channel of `audit` (src/main/java/Audit.java:")
                .contains("failures to `log:audit-failed`")
                // a route's own is not the error handling of its file
                .doesNotContain("(global")
                // what a route sends while it is not handling a failure is not its error handling
                .doesNotContain("failures to `file:parked`");
    }

    @Test
    void errorHandlingIsNotAFlowInJava() {
        String java = """
                import org.apache.camel.builder.RouteBuilder;

                public class Shop extends RouteBuilder {
                    public void configure() {
                        onException(IllegalStateException.class).handled(true).to("direct:parked");

                        from("file:orders").routeId("checkout")
                            .to("direct:charge");

                        from("direct:charge").routeId("payment-provider").errorHandler(noErrorHandler())
                            .log("charging");

                        from("direct:parked").routeId("parked")
                            .to("file:parked");
                    }
                }
                """;
        Overview o = ProjectOverview.analyze(
                Path.of("shop"), Map.of("src/main/java/Shop.java", java), ProjectOverviewTest.CATALOG);
        String md = IntegrationSummary.render(o, null, null, null, "2026-10-08");

        assertThat(md).contains("`checkout` calls `payment-provider`")
                .contains("- onException IllegalStateException (global, src/main/java/Shop.java:")
                .contains("- no error handler in `payment-provider`: failures go back to the caller");
    }

    @Test
    void factsOnlySummary() {
        Overview o = ProjectOverviewTest.overview();
        String text = IntegrationSummary.render(o, null, null, null, "2026-09-29");
        assertThat(text).contains("No AI-assisted sections yet").doesNotContain(IntegrationSummary.AI_MARK + "\n");
        assertThat(IntegrationSummary.parse(text).ai().isEmpty()).isTrue();
    }

    @Test
    void staleAiContentIsFlagged() {
        Overview o = ProjectOverviewTest.overview();
        AiContent ai = IntegrationSummary.parseAnswer(ANSWER, o);
        String text = IntegrationSummary.render(o, ai, "0000000000000000", "m", "2026-09-29");
        assertThat(text).contains("The routes changed after the AI sections were written");
        assertThat(IntegrationSummary.parse(text).fingerprint()).isEqualTo("0000000000000000");
    }

    @Test
    void pipesInDescriptionsSurvive() {
        Overview o = ProjectOverviewTest.overview();
        AiContent ai = new AiContent(null, List.of(), Map.of("audit", "Logs a | b"));
        String text = IntegrationSummary.render(o, ai, o.fingerprint(), null, "2026-09-29");
        assertThat(IntegrationSummary.parse(text).descriptions()).containsEntry("audit", "Logs a | b");
    }

    @Test
    void mergeKeepsWhatIsNotReplaced() {
        Overview o = ProjectOverviewTest.overview();
        AiContent previous = new AiContent(
                "Old overview.", List.of(new Capability("A", List.of("audit"), "x")),
                Map.of("audit", "Old audit.", "intake", "Dropped: intake has one in the source", "gone", "Dropped"));
        AiContent fresh = new AiContent(null, List.of(), Map.of("nightly", "New nightly."));
        AiContent merged = IntegrationSummary.merge(o, previous, fresh);
        assertThat(merged.overview()).isEqualTo("Old overview.");
        assertThat(merged.capabilities()).hasSize(1);
        assertThat(merged.descriptions()).containsOnlyKeys("audit", "nightly");
    }

    @Test
    void promptCarriesFactsAndMaskedExcerpts() {
        Overview o = ProjectOverviewTest.overview();
        String prompt = IntegrationSummary.userPrompt(o, ProjectOverviewTest.sources());
        assertThat(prompt).contains("Project: orders-app", "- intake from direct:intake to kafka:orders, seda:audit",
                "described as: Accepts new orders over HTTP", "Routes needing a description: ", "audit (intake.camel.yaml):")
                .doesNotContain("saslJaasConfig=secret", "apiKey=abc");
        assertThat(IntegrationSummary.systemPrompt()).contains("OVERVIEW:", "CAPABILITIES:", "DESCRIPTIONS:");
    }

    @Test
    void maskLine() {
        assertThat(IntegrationSummary.maskLine("      password: s3cret")).isEqualTo("      password: xxxxxx");
        assertThat(IntegrationSummary.maskLine("      password: \"{{db.password}}\""))
                .isEqualTo("      password: \"{{db.password}}\"");
        assertThat(IntegrationSummary.maskLine("<to uri=\"x\" accessKey=\"AKIA\"/>")).isEqualTo(
                "<to uri=\"x\" accessKey=\"xxxxxx\"/>");
        assertThat(IntegrationSummary.maskLine("uri: kafka:t?brokers=b&password=p")).doesNotContain("=p");
        assertThat(IntegrationSummary.maskLine("  message: hello")).isEqualTo("  message: hello");
    }

    @Test
    void saveToolWritesAndMerges(@TempDir Path dir) throws Exception {
        for (Map.Entry<String, String> e : ProjectOverviewTest.sources().entrySet()) {
            Files.writeString(dir.resolve(e.getKey()), e.getValue(), StandardCharsets.UTF_8);
        }
        ToolContext ctx = new ToolContext();
        ToolRegistry.execute("camel_save_project_summary", ctx, Map.of("directory", dir.toString(),
                "overview", "Handles orders.", "descriptions", "audit: Audits orders.\nnope: x", "model", "test-model"));
        ToolRegistry.execute("camel_save_project_summary", ctx, Map.of("directory", dir.toString(),
                "descriptions", "- nightly: Nightly report.", "utility", "audit, nope"));

        Summary summary = IntegrationSummary.read(dir);
        assertThat(summary.overview()).isEqualTo("Handles orders.");
        assertThat(summary.descriptions()).containsOnlyKeys("audit", "nightly");
        assertThat(summary.utility()).containsExactly("audit");

        String json = ToolRegistry.execute("camel_project_overview", ctx, Map.of("directory", dir.toString())).toString();
        assertThat(json).contains("\"upToDate\":true", "\"aiDescription\":\"Audits orders.\"")
                .doesNotContain("\"hint\"")
                // the summary file is not a route file, so writing it does not make the summary out of date
                .contains(
                        "\"routeFiles\":[\"intake.camel.yaml\",\"processing.camel.yaml\",\"Report.java\",\"urgent.camel.xml\"]");
        // the model of the first save is kept when the second does not name one
        assertThat(summary.model()).isEqualTo("test-model");

        assertThatThrownBy(() -> ToolRegistry.execute("camel_save_project_summary", ctx,
                Map.of("directory", dir.toString(), "descriptions", "nope: x")))
                .isInstanceOf(ToolExecutionException.class).hasMessageContaining("Nothing to save");
    }
}
