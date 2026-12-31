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
package org.apache.camel.impl;

import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.RouteTopologyDumper.TopologyExternalEndpoint;
import org.apache.camel.spi.RouteTopologyDumper.TopologyResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29093: the topology has the endpoints that a route uses with an enrich, a pollEnrich or a poll, and the systems
 * of an address with an expression in it.
 */
class DefaultRouteTopologyDumperEnrichTest {

    @Test
    void anEnrichAndAPollEnrichAreExternalSystems() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("kafka:orders").routeId("order")
                        .enrich("http:crm/customers?httpMethod=GET").description("Customer register")
                        .enrich().constant("http:stock/items")
                        .enrich().simple("http:payment/pay/${header.id}?x=${body?.y}")
                        .to("jms:done")
                        .pollEnrich("file:rates?fileName=today.txt", 1000)
                        .pollEnrich().simple("ftp:bank/${body?.country}?delete=true").timeout(1000).end()
                        .poll("aws2-sqs:prices");
            }
        });

        // in the order of the steps
        assertThat(externals(result)).containsExactly(
                "in kafka:orders",
                "out http:crm/customers",
                "out http:stock/items",
                "out http:payment/pay/${header.id}",
                "out jms:done",
                "out file:rates poll",
                "out ftp:bank/${body?.country} poll",
                "out aws2-sqs:prices poll");
        assertThat(result.externalEndpoints()).filteredOn(e -> "http:crm/customers".equals(e.uri()))
                .extracting(TopologyExternalEndpoint::description).containsExactly("Customer register");
        assertThat(result.edges()).isEmpty();
    }

    @Test
    void theSystemOfADynamicAddressIsShownWhenItsSchemeIsKnown() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a")
                        .toD("http:stock/items/${header.id}?throwExceptionOnFailure=false")
                        .toD("{{pay.url}}/${header.id}")
                        .wireTap("jms:audit-${header.country}").end()
                        // not known until there is a message
                        .toD("${header.target}")
                        .toD("${header.scheme}:foo")
                        .enrich().header("target")
                        // other routes of the application, but not which one
                        .toD("direct:${header.next}")
                        // not a system
                        .toD("log:${header.name}");
            }
        });

        assertThat(externals(result)).containsExactly(
                "out http:stock/items/${header.id}",
                "out {{pay.url}}/${header.id}",
                "out jms:audit-${header.country}");
        assertThat(result.edges()).isEmpty();
    }

    @Test
    void anEnrichFromAnotherRouteIsACall() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:order").routeId("order")
                        .enrich("direct:price")
                        .to("direct:ship")
                        .enrich("seda:stock");
                from("direct:price").routeId("price").log(LoggingLevel.INFO, "price");
                from("direct:ship").routeId("ship").log(LoggingLevel.INFO, "ship");
                from("seda:stock").routeId("stock").log(LoggingLevel.INFO, "stock");
            }
        });

        // in the order of the calls, and the route waits for the answer
        assertThat(edges(result)).containsExactly("order->price waits", "order->ship waits", "order->stock waits");
        assertThat(result.externalEndpoints()).isEmpty();
    }

    @Test
    void whatARouteReadsComesFromTheRouteThatSendsIt() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:order").routeId("order").to("seda:buffer").to("file:outbox");
                from("timer:report").routeId("report").pollEnrich("seda:buffer", 0).pollEnrich("file:outbox", 0);
                from("timer:copy").routeId("copy").poll("seda:buffer");
                // reads what it wrote by itself
                from("timer:self").routeId("self").to("file:work").pollEnrich("file:work", 0);
            }
        });

        assertThat(edges(result)).containsExactly("order->report", "order->copy");
        assertThat(result.edges()).extracting(e -> e.endpoint() + " " + e.connectionType())
                .containsExactly("seda:buffer internal", "seda:buffer internal");
        // no line for the outbox, as the order does not start the report: both have it as a system
        assertThat(externals(result)).containsExactly("out file:outbox", "out file:outbox poll", "out file:work");
    }

    @Test
    void aPollIsNoCallOfTheRouteThatConsumesFromTheSameEndpoint() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("timer:report").routeId("report").poll("seda:orders").poll("kafka:events");
                from("seda:orders").routeId("order").log(LoggingLevel.INFO, "order");
                from("kafka:events").routeId("events").log(LoggingLevel.INFO, "event");
            }
        });

        assertThat(result.edges()).isEmpty();
        // both read from kafka
        assertThat(externals(result)).containsExactly("out kafka:events poll", "in kafka:events");
    }

    @Test
    void whatIsSentOnAnErrorStaysASystem() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:order").routeId("order")
                        .onException(Exception.class).to("file:failed").end()
                        .log(LoggingLevel.INFO, "order");
                from("timer:retry").routeId("retry").pollEnrich("file:failed", 0);
            }
        });

        assertThat(result.edges()).isEmpty();
        assertThat(externals(result)).containsExactly("out file:failed", "out file:failed poll");
    }

    private static List<String> externals(TopologyResult result) {
        return result.externalEndpoints().stream()
                .map(e -> e.direction() + " " + e.uri() + (e.poll() ? " poll" : "")).toList();
    }

    private static List<String> edges(TopologyResult result) {
        return result.edges().stream()
                .map(e -> e.fromRouteId() + "->" + e.toRouteId() + (e.reply() ? " waits" : "")).toList();
    }

    private static TopologyResult topology(RouteBuilder routes) throws Exception {
        // the topology is made from the model: the routes are not started, so the components are not needed
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(routes);
            return new DefaultRouteTopologyDumper().dumpTopology(context);
        }
    }
}
