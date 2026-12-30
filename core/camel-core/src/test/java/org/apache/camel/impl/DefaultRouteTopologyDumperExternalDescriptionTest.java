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

import java.util.Map;
import java.util.stream.Collectors;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.spi.RouteTopologyDumper.TopologyExternalEndpoint;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29051: an external system has the description of the EIP that sends to it, or of the from of the route.
 */
class DefaultRouteTopologyDumperExternalDescriptionTest {

    @Test
    void theDescriptionIsTheOneOfTheEipOrTheFrom() throws Exception {
        Map<String, String> descriptions = descriptions(new RouteBuilder() {
            @Override
            public void configure() {
                RouteDefinition order = from("kafka:orders").routeId("order").description("Handles an order");
                order.getInput().setDescription("The web shop");
                order.to("{{payment.url}}").description("Payment provider")
                        .toD("http:stock").description("Stock service")
                        .wireTap("jms:audit").description("Audit log").end()
                        .poll("ftp:prices").description("Price list")
                        .to("http:plain");
                from("kafka:returns").routeId("return").description("Handles a return").to("direct:none");
            }
        });

        assertThat(descriptions)
                .containsEntry("order in kafka:orders", "The web shop")
                .containsEntry("order out {{payment.url}}", "Payment provider")
                .containsEntry("order out http:stock", "Stock service")
                .containsEntry("order out jms:audit", "Audit log")
                .containsEntry("order out ftp:prices", "Price list")
                .containsEntry("order out http:plain", "")
                // the description of the route is not the one of the system
                .containsEntry("return in kafka:returns", "");
    }

    @Test
    void theFirstDescriptionIsUsedWhenARouteSendsToASystemMoreThanOnce() throws Exception {
        Map<String, String> descriptions = descriptions(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:pay").routeId("pay")
                        .to("http:payment?httpMethod=GET")
                        .to("http:payment").description("Payment provider")
                        .toD("http:payment").description("Payment provider again");
            }
        });

        assertThat(descriptions).containsExactly(Map.entry("pay out http:payment", "Payment provider"));
    }

    @Test
    void aContractFirstRestHasTheDescriptionOfTheRest() throws Exception {
        Map<String, String> descriptions = descriptions(new RouteBuilder() {
            @Override
            public void configure() {
                from("rest-openapi:api/orders.yaml").routeId("api").description("Order API").to("direct:none");
            }
        });

        assertThat(descriptions).containsExactly(Map.entry("api in rest-openapi:api/orders.yaml", "Order API"));
    }

    @Test
    void anExternalEndpointOfBeforeHasNoDescription() {
        assertThat(new TopologyExternalEndpoint("out-a-0", "http:b", "http", "out", "a").description()).isNull();
    }

    private static Map<String, String> descriptions(RouteBuilder routes) throws Exception {
        // the topology is made from the model: the routes are not started, so the components are not needed
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(routes);
            return new DefaultRouteTopologyDumper().dumpTopology(context).externalEndpoints().stream()
                    .collect(Collectors.toMap(e -> e.routeId() + " " + e.direction() + " " + e.uri(),
                            e -> e.description() != null ? e.description() : ""));
        }
    }
}
