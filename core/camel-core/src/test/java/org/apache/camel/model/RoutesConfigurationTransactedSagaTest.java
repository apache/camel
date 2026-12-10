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
package org.apache.camel.model;

import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.component.rest.DummyRestConsumerFactory;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.saga.InMemorySagaService;
import org.apache.camel.spi.Policy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A route configuration can declare a transacted and a saga, which then wrap the routes it applies to, as if each route
 * had its own transacted or saga (CAMEL-27580).
 */
public class RoutesConfigurationTransactedSagaTest extends ContextTestSupport {

    private final TagPolicy configPolicy = new TagPolicy("config");
    private final TagPolicy otherPolicy = new TagPolicy("other");
    private final TagPolicy routePolicy = new TagPolicy("route");

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("configPolicy", configPolicy);
        context.getRegistry().bind("otherPolicy", otherPolicy);
        context.getRegistry().bind("routePolicy", routePolicy);
        context.getRegistry().bind("dummy-rest", new DummyRestConsumerFactory());
        return context;
    }

    @Test
    public void testTransactedAppliesToMatchingRoutesOnly() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("tx").transacted("configPolicy");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("tx")
                        .setBody(simple("${body}-1")).setBody(simple("${body}-2")).to("mock:a");
                from("direct:b").routeId("b").routeConfigurationId("tx")
                        .to("mock:b");
                from("direct:c").routeId("c")
                        .to("mock:c");
            }
        });
        context.start();

        getMockEndpoint("mock:a").expectedBodiesReceived("x-1-2");
        getMockEndpoint("mock:a").expectedHeaderReceived("policy", "config");
        getMockEndpoint("mock:b").expectedHeaderReceived("policy", "config");
        getMockEndpoint("mock:c").expectedMessageCount(1);
        getMockEndpoint("mock:c").message(0).header("policy").isNull();

        template.sendBody("direct:a", "x");
        template.sendBody("direct:b", "x");
        template.sendBody("direct:c", "x");

        assertMockEndpointsSatisfied();
        // the policy wraps each of the two routes once, not the route without the configuration
        assertEquals(2, configPolicy.wraps.get());

        // each route is wrapped by a copy of its own, so the steps of one route do not end up in another
        TransactedDefinition txA = assertSingleTransacted("a");
        TransactedDefinition txB = assertSingleTransacted("b");
        assertNotSame(txA, txB);
        assertEquals(3, txA.getOutputs().size());
        assertEquals(1, txB.getOutputs().size());
        assertInstanceOf(ToDefinition.class, txB.getOutputs().get(0));
        // the definition of the route configuration only holds the settings
        RouteConfigurationDefinition config = context.getRouteConfigurationDefinition("tx");
        assertTrue(config.getTransacted().getOutputs().isEmpty());
        assertSame(config, txA.getRouteConfiguration());
    }

    @Test
    public void testRouteOwnTransactedWins() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("tx").transacted("configPolicy");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("tx")
                        .transacted("routePolicy")
                        .to("mock:a");
            }
        });
        context.start();

        getMockEndpoint("mock:a").expectedHeaderReceived("policy", "route");
        template.sendBody("direct:a", "x");
        assertMockEndpointsSatisfied();

        assertEquals(0, configPolicy.wraps.get());
        assertEquals(1, routePolicy.wraps.get());
        assertEquals("routePolicy", assertSingleTransacted("a").getRef());
    }

    @Test
    public void testLastMatchingConfigurationWins() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("first").transacted("configPolicy");
                routeConfiguration("second").transacted("otherPolicy");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("first,second")
                        .to("mock:a");
            }
        });
        context.start();

        getMockEndpoint("mock:a").expectedHeaderReceived("policy", "other");
        template.sendBody("direct:a", "x");
        assertMockEndpointsSatisfied();

        assertEquals(0, configPolicy.wraps.get());
        assertEquals(1, otherPolicy.wraps.get());
    }

    @Test
    public void testSagaInsideTransacted() throws Exception {
        context.addService(new InMemorySagaService());
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                RouteConfigurationDefinition config = routeConfiguration("both");
                config.transacted("configPolicy");
                config.saga();
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("both")
                        .to("mock:a");
            }
        });
        context.start();

        getMockEndpoint("mock:a").expectedHeaderReceived("policy", "config");
        // the exchange runs in a saga
        getMockEndpoint("mock:a").message(0).header("Long-Running-Action").isNotNull();
        template.sendBody("direct:a", "x");
        assertMockEndpointsSatisfied();

        TransactedDefinition tx = assertSingleTransacted("a");
        assertEquals(1, tx.getOutputs().size());
        SagaDefinition saga = assertInstanceOf(SagaDefinition.class, tx.getOutputs().get(0));
        assertInstanceOf(ToDefinition.class, saga.getOutputs().get(0));
    }

    @Test
    public void testSagaCompensatesOnFailure() throws Exception {
        context.addService(new InMemorySagaService());
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("saga").saga().compensation("direct:compensate");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("saga")
                        .to("mock:a")
                        .throwException(new IllegalStateException("Forced"));

                // the compensation route does not use the route configuration
                from("direct:compensate").routeId("compensate")
                        .to("mock:compensate");
            }
        });
        context.start();

        getMockEndpoint("mock:a").expectedMessageCount(1);
        getMockEndpoint("mock:compensate").expectedMessageCount(1);

        assertThrows(Exception.class, () -> template.sendBody("direct:a", "x"));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testTransactedWithStepsIsRejected() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("tx").transacted("configPolicy").to("mock:extra");
            }
        });

        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("tx")
                        .to("mock:a");
            }
        }));
        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, rootCause(e));
        assertEquals("The transacted of route configuration tx cannot have steps, as it wraps the steps of the routes"
                     + " it applies to",
                cause.getMessage());
    }

    @Test
    public void testChecksumIsThatOfTheRouteAsWritten() throws Exception {
        RouteBuilder routes = new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("tx")
                        .to("mock:a");
            }
        };
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("tx").transacted("configPolicy");
            }
        });
        context.addRoutes(routes);

        String withConfiguration = context.getRouteDefinition("a").getChecksum();
        assertNotNull(withConfiguration);

        try (CamelContext other = new DefaultCamelContext()) {
            other.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:a").routeId("a").routeConfigurationId("tx")
                            .to("mock:a");
                }
            });
            assertEquals(((ModelCamelContext) other).getRouteDefinition("a").getChecksum(), withConfiguration);
        }
    }

    @Test
    public void testAdviceWithKeepsOneTransacted() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("tx").transacted("configPolicy");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("tx")
                        .to("mock:a");
            }
        });

        // the advised route is prepared again, and must not get a second transacted from the route configuration
        AdviceWith.adviceWith(context, "a", a -> a.weaveAddLast().to("mock:advised"));
        context.start();

        getMockEndpoint("mock:a").expectedHeaderReceived("policy", "config");
        getMockEndpoint("mock:advised").expectedMessageCount(1);
        template.sendBody("direct:a", "x");
        assertMockEndpointsSatisfied();

        assertSingleTransacted("a");
    }

    @Test
    public void testAdviceWithWeaveByIdWithTransactedAndSaga() throws Exception {
        context.addService(new InMemorySagaService());
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                RouteConfigurationDefinition config = routeConfiguration("both");
                config.transacted("configPolicy");
                config.saga();
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("both")
                        .to("mock:a").id("x");
            }
        });

        // adviceWith finds the step by the parent it was moved into (the saga), not the route it was written in
        AdviceWith.adviceWith(context, "a", a -> a.weaveById("x").replace().to("mock:y"));
        context.start();

        getMockEndpoint("mock:a").expectedMessageCount(0);
        getMockEndpoint("mock:y").expectedHeaderReceived("policy", "config");
        template.sendBody("direct:a", "x");
        assertMockEndpointsSatisfied();

        SagaDefinition saga = assertInstanceOf(SagaDefinition.class, assertSingleTransacted("a").getOutputs().get(0));
        assertEquals(1, saga.getOutputs().size());
        assertSame(saga, saga.getOutputs().get(0).getParent());
    }

    @Test
    public void testTransactedInOnCompletionIsNotTheRouteOwn() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("tx").transacted("configPolicy");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("tx")
                        .onCompletion().transacted("otherPolicy").to("mock:oc").end().end()
                        .to("mock:a");
            }
        });
        context.start();

        // a transacted in the onCompletion of the route only wraps the onCompletion, so the route body still gets the
        // transacted of the route configuration
        getMockEndpoint("mock:a").expectedHeaderReceived("policy", "config");
        getMockEndpoint("mock:oc").expectedHeaderReceived("policy", "other");
        template.sendBody("direct:a", "x");
        assertMockEndpointsSatisfied();

        assertEquals(1, configPolicy.wraps.get());
    }

    @Test
    public void testDuplicateIdsInWrappedRoutesAreDetected() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("tx").transacted("configPolicy");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("tx").to("mock:a").id("dup");
                from("direct:b").routeId("b").routeConfigurationId("tx").to("mock:b").id("dup");
            }
        });

        // the steps of the routes are inside the transacted of the route configuration, and still checked
        Exception e = assertThrows(Exception.class, () -> context.start());
        assertTrue(e.getMessage().contains("Duplicate id detected: dup"), e.getMessage());
    }

    @Test
    public void testCustomIdIsNotCopiedToTheRoutes() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("tx").transacted("configPolicy").id("tx");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("tx").to("mock:a");
                from("direct:b").routeId("b").routeConfigurationId("tx").to("mock:b");
            }
        });
        context.start();

        // the copy of each route gets a node id of its own, not the same custom id in every route
        TransactedDefinition txA = assertSingleTransacted("a");
        TransactedDefinition txB = assertSingleTransacted("b");
        assertNull(txA.getCustomId());
        assertNull(txB.getCustomId());
        assertNotEquals(txA.getId(), txB.getId());
    }

    @Test
    public void testRestRouteIsInlinedAndWrappedOnce() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                // without an id, so it applies to the direct route (and is skipped for the rest route)
                routeConfiguration().transacted("configPolicy");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().host("localhost").inlineRoutes(true);
                rest("/say/hello").get().to("direct:hello");
                from("direct:hello").to("mock:hello");
            }
        });
        context.start();

        getMockEndpoint("mock:hello").expectedHeaderReceived("policy", "config");
        template.requestBody("seda:get-say-hello", "x");
        assertMockEndpointsSatisfied();

        // the direct route is inlined into the rest route, which is wrapped once, by the transacted of the direct route
        assertEquals(1, context.getRoutes().size());
        assertEquals(1, configPolicy.wraps.get());
    }

    @Test
    public void testAdviceWithWeaveByIdWithTransacted() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("tx").transacted("configPolicy");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").routeConfigurationId("tx")
                        .to("mock:a").id("x");
            }
        });

        // the step moved into the transacted gets it as parent when the route is prepared. Assert it before adviceWith:
        // adviceWith prepares the route again, and initParent then sets the parents anyway. weaveById alone cannot tell,
        // as AdviceWithTasks also looks into the last output when all outputs of the parent (the route) are abstract
        TransactedDefinition prepared = assertSingleTransacted("a");
        assertSame(prepared, prepared.getOutputs().get(0).getParent());

        AdviceWith.adviceWith(context, "a", a -> a.weaveById("x").replace().to("mock:y"));
        context.start();

        getMockEndpoint("mock:a").expectedMessageCount(0);
        getMockEndpoint("mock:y").expectedHeaderReceived("policy", "config");
        template.sendBody("direct:a", "x");
        assertMockEndpointsSatisfied();

        TransactedDefinition transacted = assertSingleTransacted("a");
        assertEquals(1, transacted.getOutputs().size());
        assertSame(transacted, transacted.getOutputs().get(0).getParent());
    }

    @Test
    public void testDuplicateIdsInTransactedOfTheRouteAreDetected() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").transacted("otherPolicy")
                        .to("mock:a").id("dup")
                        .to("mock:b").id("dup");
            }
        });

        // a transacted of the route itself, without route configuration: its steps were not checked before
        Exception e = assertThrows(Exception.class, () -> context.start());
        assertTrue(e.getMessage().contains("Duplicate id detected: dup"), e.getMessage());
    }

    @Test
    public void testDuplicateIdsInSagaOfTheRouteAreDetected() throws Exception {
        context.addService(new InMemorySagaService());
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").saga()
                        .to("mock:a").id("dup")
                        .to("mock:b").id("dup");
            }
        });

        Exception e = assertThrows(Exception.class, () -> context.start());
        assertTrue(e.getMessage().contains("Duplicate id detected: dup"), e.getMessage());
    }

    @Test
    public void testCustomIdOfTransactedOfTheRouteIsNotChecked() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").transacted("otherPolicy").id("tx").to("mock:a");
                from("direct:b").routeId("b").transacted("otherPolicy").id("tx").to("mock:b");
            }
        });

        // only the steps inside a transacted are checked, not the id of the transacted itself, as before
        context.start();

        getMockEndpoint("mock:a").expectedHeaderReceived("policy", "other");
        template.sendBody("direct:a", "x");
        assertMockEndpointsSatisfied();
    }

    @Test
    public void testRestRouteIsNotWrappedWhenNotInlined() throws Exception {
        context.addRoutes(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                // without an id, so it is selected for both routes, and skipped for the rest route
                routeConfiguration().transacted("configPolicy");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().host("localhost").inlineRoutes(false);
                rest("/say/hello").get().to("direct:hello");
                from("direct:hello").routeId("hello").to("mock:hello");
            }
        });
        context.start();

        getMockEndpoint("mock:hello").expectedHeaderReceived("policy", "config");
        template.requestBody("seda:get-say-hello", "x");
        assertMockEndpointsSatisfied();

        // only the direct route is wrapped, so the exchange gets one transaction, not one per route
        assertEquals(2, context.getRoutes().size());
        assertEquals(1, configPolicy.wraps.get());
        assertSingleTransacted("hello");
        RouteDefinition rest = context.getRouteDefinitions().stream()
                .filter(r -> Boolean.TRUE.equals(r.isRest())).findFirst().orElseThrow();
        assertTrue(rest.getOutputs().stream().noneMatch(TransactedDefinition.class::isInstance), rest.toString());
    }

    private TransactedDefinition assertSingleTransacted(String routeId) {
        RouteDefinition route = context.getRouteDefinition(routeId);
        assertEquals(1, route.getOutputs().size(), "The route should have the transacted as single output");
        return assertInstanceOf(TransactedDefinition.class, route.getOutputs().get(0));
    }

    private static Throwable rootCause(Throwable e) {
        Throwable answer = e;
        while (answer.getCause() != null) {
            answer = answer.getCause();
        }
        return answer;
    }

    /**
     * A policy that tags the exchange with its name, and counts how many routes it wraps
     */
    private static final class TagPolicy implements Policy {

        private final String name;
        private final AtomicInteger wraps = new AtomicInteger();

        private TagPolicy(String name) {
            this.name = name;
        }

        @Override
        public void beforeWrap(Route route, NamedNode definition) {
            // noop
        }

        @Override
        public Processor wrap(Route route, Processor processor) {
            wraps.incrementAndGet();
            return exchange -> {
                exchange.getMessage().setHeader("policy", name);
                processor.process(exchange);
            };
        }
    }
}
