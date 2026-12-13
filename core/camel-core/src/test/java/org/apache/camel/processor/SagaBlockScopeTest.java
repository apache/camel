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
package org.apache.camel.processor;

import java.io.StringReader;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.SagaCompletionMode;
import org.apache.camel.model.SagaPropagation;
import org.apache.camel.saga.InMemorySagaService;
import org.apache.camel.xml.in.ModelParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A saga is a block, as a circuit breaker: it only covers the steps nested in it. It completes (AUTO) when the block
 * ends, and the steps after the block run outside the saga, so a failure there does not compensate the saga.
 */
public class SagaBlockScopeTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext answer = super.createCamelContext();
        answer.addService(new InMemorySagaService());
        return answer;
    }

    @Test
    public void testStepsAfterTheBlockRunOutsideTheSaga() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .saga().compensation("mock:compensate").completion("mock:complete")
                            .to("mock:inside")
                        .end()
                        .process(recordCount("mock:complete", "completedBefore"))
                        .to("mock:after");
            }
        });
        context.start();

        getMockEndpoint("mock:compensate").expectedMessageCount(0);
        getMockEndpoint("mock:complete").expectedMessageCount(1);
        getMockEndpoint("mock:inside").expectedMessageCount(1);
        getMockEndpoint("mock:after").expectedMessageCount(1);

        template.sendBody("direct:start", "x");

        assertMockEndpointsSatisfied();
        assertThat(sagaId("mock:inside")).isNotNull();
        // the saga completed when the block ended, before the step after it, which is not part of the saga
        Exchange after = getMockEndpoint("mock:after").getReceivedExchanges().get(0);
        assertThat(after.getMessage().getHeader("completedBefore", Integer.class)).isEqualTo(1);
        assertThat(sagaId("mock:after")).isNull();
    }

    @Test
    public void testFailureInsideTheBlockCompensates() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .saga().compensation("mock:compensate").completion("mock:complete")
                            .to("mock:inside")
                            .throwException(new IllegalStateException("inside"))
                        .end()
                        .to("mock:after");
            }
        });
        context.start();

        getMockEndpoint("mock:compensate").expectedMessageCount(1);
        getMockEndpoint("mock:complete").expectedMessageCount(0);
        getMockEndpoint("mock:after").expectedMessageCount(0);

        assertThatThrownBy(() -> template.sendBody("direct:start", "x")).hasStackTraceContaining("inside");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFailureAfterTheBlockDoesNotCompensate() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .saga().compensation("mock:compensate").completion("mock:complete")
                            .to("mock:inside")
                        .end()
                        .throwException(new IllegalStateException("after"));
            }
        });
        context.start();

        getMockEndpoint("mock:inside").expectedMessageCount(1);
        getMockEndpoint("mock:complete").expectedMessageCount(1);
        getMockEndpoint("mock:compensate").expectedMessageCount(0);

        assertThatThrownBy(() -> template.sendBody("direct:start", "x")).hasStackTraceContaining("after");

        // the saga was completed when the block ended, so the failure after it does not compensate it
        assertMockEndpointsSatisfied();
    }

    @Test
    public void testManualCompletionKeepsTheSagaOpenAfterTheBlock() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .saga().completionMode(SagaCompletionMode.MANUAL)
                            .compensation("mock:compensate").completion("mock:complete")
                            .to("mock:inside")
                        .end()
                        .process(recordCount("mock:complete", "completedBefore"))
                        .to("mock:after")
                        .to("saga:complete");
            }
        });
        context.start();

        getMockEndpoint("mock:complete").expectedMessageCount(1);
        getMockEndpoint("mock:compensate").expectedMessageCount(0);

        template.sendBody("direct:start", "x");

        assertMockEndpointsSatisfied();
        // a manual saga is not completed when the block ends: the exchange still belongs to it after the block, until
        // saga:complete completes it
        Exchange after = getMockEndpoint("mock:after").getReceivedExchanges().get(0);
        assertThat(after.getMessage().getHeader("completedBefore", Integer.class)).isZero();
        assertThat(sagaId("mock:after")).isNotNull().isEqualTo(sagaId("mock:inside"));
    }

    @Test
    public void testNestedRequiredSagaJoinsTheOuterSaga() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .saga().completion("mock:outerComplete")
                            .to("mock:outer")
                            .saga().completion("mock:innerComplete")
                                .to("mock:inner")
                            .end()
                            .process(recordCount("mock:innerComplete", "innerCompletedBefore"))
                            .to("mock:afterInner")
                        .end()
                        .to("mock:after");
            }
        });
        context.start();

        getMockEndpoint("mock:outerComplete").expectedMessageCount(1);
        getMockEndpoint("mock:innerComplete").expectedMessageCount(1);

        template.sendBody("direct:start", "x");

        assertMockEndpointsSatisfied();
        // the inner saga is part of the outer saga, which completes both at the end of the outer block
        assertThat(sagaId("mock:inner")).isNotNull().isEqualTo(sagaId("mock:outer"));
        Exchange afterInner = getMockEndpoint("mock:afterInner").getReceivedExchanges().get(0);
        assertThat(afterInner.getMessage().getHeader("innerCompletedBefore", Integer.class)).isZero();
        assertThat(sagaId("mock:afterInner")).isEqualTo(sagaId("mock:outer"));
        assertThat(sagaId("mock:after")).isNull();
    }

    @Test
    public void testNestedRequiresNewSagaCompletesAtTheEndOfItsBlock() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .saga().completion("mock:outerComplete")
                            .to("mock:outer")
                            .saga().propagation(SagaPropagation.REQUIRES_NEW).completion("mock:innerComplete")
                                .to("mock:inner")
                            .end()
                            .process(recordCount("mock:innerComplete", "innerCompletedBefore"))
                            .to("mock:afterInner")
                        .end();
            }
        });
        context.start();

        getMockEndpoint("mock:outerComplete").expectedMessageCount(1);
        getMockEndpoint("mock:innerComplete").expectedMessageCount(1);

        template.sendBody("direct:start", "x");

        assertMockEndpointsSatisfied();
        // the inner saga is a saga of its own, completed when its block ends, and the outer saga goes on after it
        assertThat(sagaId("mock:inner")).isNotNull().isNotEqualTo(sagaId("mock:outer"));
        Exchange afterInner = getMockEndpoint("mock:afterInner").getReceivedExchanges().get(0);
        assertThat(afterInner.getMessage().getHeader("innerCompletedBefore", Integer.class)).isEqualTo(1);
        assertThat(sagaId("mock:afterInner")).isEqualTo(sagaId("mock:outer"));
    }

    @Test
    public void testTwoSagasInOneRoute() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .saga().completion("mock:firstComplete")
                            .to("mock:first")
                        .end()
                        .to("mock:between")
                        .saga().completion("mock:secondComplete")
                            .to("mock:second")
                        .end();
            }
        });
        context.start();

        getMockEndpoint("mock:firstComplete").expectedMessageCount(1);
        getMockEndpoint("mock:secondComplete").expectedMessageCount(1);

        template.sendBody("direct:start", "x");

        assertMockEndpointsSatisfied();
        assertThat(sagaId("mock:first")).isNotNull();
        assertThat(sagaId("mock:second")).isNotNull().isNotEqualTo(sagaId("mock:first"));
        assertThat(sagaId("mock:between")).isNull();
    }

    @Test
    public void testXmlStepsAfterTheSagaRunOutsideTheSaga() throws Exception {
        addXmlRoutes("""
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                  <route>
                    <from uri="direct:start"/>
                    <to uri="mock:before"/>
                    <saga compensation="mock:compensate" completion="mock:complete">
                      <to uri="mock:inside"/>
                    </saga>
                    <to uri="mock:after"/>
                    <throwException exceptionType="java.lang.IllegalStateException" message="after"/>
                  </route>
                </routes>
                """);
        context.start();

        getMockEndpoint("mock:complete").expectedMessageCount(1);
        getMockEndpoint("mock:compensate").expectedMessageCount(0);

        assertThatThrownBy(() -> template.sendBody("direct:start", "x")).hasStackTraceContaining("after");

        assertMockEndpointsSatisfied();
        assertThat(sagaId("mock:before")).isNull();
        assertThat(sagaId("mock:inside")).isNotNull();
        assertThat(sagaId("mock:after")).isNull();
    }

    @Test
    public void testEmptySagaIsRejected() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("myRoute")
                        .saga().compensation("mock:compensate");
            }
        });

        assertThatThrownBy(() -> context.start())
                .hasStackTraceContaining("The saga in route myRoute has no steps");
    }

    @Test
    public void testXmlEmptySagaIsRejected() throws Exception {
        // the steps after an empty saga were part of the saga before, so the route is rejected instead of running
        // these steps outside of the saga
        addXmlRoutes("""
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                  <route id="myRoute">
                    <from uri="direct:start"/>
                    <saga compensation="mock:compensate"/>
                    <to uri="mock:after"/>
                  </route>
                </routes>
                """);

        assertThatThrownBy(() -> context.start())
                .hasStackTraceContaining("The saga in route myRoute has no steps");
    }

    @Test
    public void testTransactedInsideSagaIsRejected() {
        assertThatThrownBy(() -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .saga()
                        .transacted()
                        .to("mock:inside");
            }
        })).hasStackTraceContaining("The transacted cannot be inside a saga");
    }

    @Test
    public void testXmlTransactedInsideSagaIsRejected() throws Exception {
        addXmlRoutes("""
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                  <route>
                    <from uri="direct:start"/>
                    <saga>
                      <transacted/>
                      <to uri="mock:inside"/>
                    </saga>
                  </route>
                </routes>
                """);

        assertThatThrownBy(() -> context.start())
                .hasStackTraceContaining("The transacted cannot be inside a saga");
    }

    private Processor recordCount(String mock, String header) {
        return exchange -> exchange.getMessage().setHeader(header, getMockEndpoint(mock).getReceivedCounter());
    }

    private String sagaId(String mock) {
        Exchange exchange = getMockEndpoint(mock).getReceivedExchanges().get(0);
        return exchange.getMessage().getHeader(Exchange.SAGA_LONG_RUNNING_ACTION, String.class);
    }

    private void addXmlRoutes(String xml) throws Exception {
        List<RouteDefinition> routes
                = new ModelParser(new StringReader(xml)).parseRoutesDefinition().orElseThrow().getRoutes();
        ((ModelCamelContext) context).addRouteDefinitions(routes);
    }
}
