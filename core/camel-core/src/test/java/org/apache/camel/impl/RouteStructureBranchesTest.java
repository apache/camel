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
import org.apache.camel.NamedNode;
import org.apache.camel.builder.AdviceWithTasks;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.CircuitBreakerDefinition;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.ToDefinition;
import org.apache.camel.spi.ModelDumpLine;
import org.apache.camel.spi.RouteTopologyDumper.TopologyEdge;
import org.apache.camel.support.PluginHelper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The branches of an EIP that are not among its outputs, the fallback of a circuit breaker and the cases of a switch,
 * are in the structure and in the topology of the routes. The routes are not started: there is no circuit breaker
 * implementation in camel-core.
 */
class RouteStructureBranchesTest {

    @Test
    void theFallbackOfACircuitBreaker() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").routeId("start")
                            .circuitBreaker()
                            .to("direct:service")
                            .onFallback()
                            .setBody(constant("none")).to("direct:cached")
                            .end()
                            .to("mock:result");
                    from("direct:service").routeId("service").to("mock:service");
                    from("direct:cached").routeId("cached").to("mock:cached");
                }
            });

            List<ModelDumpLine> lines
                    = PluginHelper.getModelToStructureDumper(context).dumpStructure(context, "start", false);
            assertThat(lines).extracting(l -> l.level() + " " + l.type()).containsExactly(
                    "0 route", "1 from", "2 circuitBreaker", "3 to", "3 onFallback", "4 setBody", "4 to", "2 to");
            // the steps of the fallback have lines of their own
            assertThat(lines.get(4).code()).isEqualTo("onFallback");

            assertThat(edges(context)).containsExactlyInAnyOrder("start->service", "start->cached");
        }
    }

    @Test
    void theFallbackIsAChildAndNotAnOutput() throws Exception {
        try (ModelCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").circuitBreaker().to("mock:a").onFallback().to("mock:b").end();
                    from("direct:other").circuitBreaker().to("mock:a").end();
                }
            });

            CircuitBreakerDefinition cb
                    = (CircuitBreakerDefinition) context.getRouteDefinitions().get(0).getOutputs().get(0);
            assertThat(cb.getOutputs()).extracting(NamedNode::getShortName).containsExactly("to");
            assertThat(cb.getChildren()).extracting(NamedNode::getShortName).containsExactly("to", "onFallback");
            assertThat(cb.getChildren().get(1).getChildren()).extracting(NamedNode::getLabel).containsExactly("to[mock:b]");

            cb = (CircuitBreakerDefinition) context.getRouteDefinitions().get(1).getOutputs().get(0);
            assertThat(cb.getChildren()).extracting(NamedNode::getShortName).containsExactly("to");
        }
    }

    @Test
    void theCasesOfASwitch() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:tickets").routeId("tickets")
                            .doSwitch(header("kind"))
                            .doCase("billing", "direct:billing")
                            .otherwise("direct:review");
                    from("direct:billing").routeId("billing").to("mock:billing");
                    from("direct:review").routeId("review").to("mock:review");
                }
            });

            assertThat(edges(context)).containsExactlyInAnyOrder("tickets->billing", "tickets->review");
        }
    }

    @Test
    void aDuplicateIdInTheFallbackIsDetected() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").routeId("start")
                            .to("mock:a").id("send")
                            .circuitBreaker().to("mock:b").onFallback().to("mock:c").id("send").end();
                }
            });

            assertThatThrownBy(context::start).hasStackTraceContaining("Duplicate id detected: send");
        }
    }

    @Test
    void anIdInTheFallbackIsOfTheStepBeforeIt() throws Exception {
        try (ModelCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").routeId("start")
                            .circuitBreaker().to("mock:a").id("a")
                            .onFallback().id("fallback").setBody(constant("none")).id("none").to("mock:b").id("b")
                            .end().id("breaker");
                }
            });

            CircuitBreakerDefinition cb
                    = (CircuitBreakerDefinition) context.getRouteDefinition("start").getOutputs().get(0);
            assertThat(cb.getId()).isEqualTo("breaker");
            assertThat(cb.getOutputs()).extracting(NamedNode::getId).containsExactly("a");
            assertThat(cb.getOnFallback().getId()).isEqualTo("fallback");
            assertThat(cb.getOnFallback().getOutputs()).extracting(NamedNode::getId).containsExactly("none", "b");
        }
    }

    @Test
    void adviceWithReachesTheFallback() throws Exception {
        try (ModelCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").routeId("start")
                            .circuitBreaker().to("mock:a").onFallback().to("direct:cached").id("cached").end();
                }
            });

            CircuitBreakerDefinition cb
                    = (CircuitBreakerDefinition) context.getRouteDefinition("start").getOutputs().get(0);
            RouteDefinition route = context.getRouteDefinition("start");
            AdviceWithTasks.replaceById(route, "cached", new ToDefinition("mock:cached"), false, false, 0, 0, -1).task();

            assertThat(cb.getOnFallback().getOutputs()).extracting(NamedNode::getLabel).containsExactly("to[mock:cached]");
        }
    }

    @Test
    void aSagaHasItsOwnName() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:order").routeId("order").saga().to("mock:credit").end();
                }
            });

            List<ModelDumpLine> lines
                    = PluginHelper.getModelToStructureDumper(context).dumpStructure(context, "order", false);
            assertThat(lines).extracting(ModelDumpLine::type).containsExactly("route", "from", "saga", "to");
        }
    }

    private static List<String> edges(CamelContext context) {
        List<TopologyEdge> edges = new DefaultRouteTopologyDumper().dumpTopology(context).edges();
        return edges.stream().map(e -> e.fromRouteId() + "->" + e.toRouteId()).toList();
    }
}
