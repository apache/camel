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

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Expression;
import org.apache.camel.FailedToCreateRouteException;
import org.apache.camel.NoSuchEndpointException;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.builder.EndpointConsumerBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.builder.TemplatedRouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.PollEnrichDefinition;
import org.apache.camel.model.language.ConstantExpression;
import org.apache.camel.support.EndpointHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.apache.camel.builder.Builder.constant;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 15, unit = TimeUnit.SECONDS)
public class PollEnrichEndpointConsumerBuilderTest {

    private static final AggregationStrategy CONCAT = (oldExchange, newExchange) -> {
        String body = oldExchange.getMessage().getBody(String.class) + ":" + newExchange.getMessage().getBody(String.class);
        oldExchange.getMessage().setBody(body);
        return oldExchange;
    };

    private static EndpointConsumerBuilder stubBuilder(String rawUri) {
        return new EndpointConsumerBuilder() {
            @Override
            public String getRawUri() {
                return rawUri;
            }

            @Override
            public void doSetProperty(String name, Object value) {
            }

            @Override
            public void doSetMultiValueProperty(String name, String key, Object value) {
            }

            @Override
            public void doSetMultiValueProperties(String name, String prefix, Map<String, Object> values) {
            }

            @Override
            public Expression expr(CamelContext camelContext) {
                Objects.requireNonNull(camelContext, "CamelContext must not be null");
                String resolved = EndpointHelper.resolveEndpointUriPropertyPlaceholders(camelContext, rawUri);
                return camelContext.resolveLanguage("simple").createExpression(resolved);
            }

            @Override
            public Endpoint resolve(CamelContext context) throws NoSuchEndpointException {
                return context.getEndpoint(rawUri);
            }

            @Override
            public <T extends Endpoint> T resolve(CamelContext context, Class<T> endpointType) throws NoSuchEndpointException {
                return context.getEndpoint(rawUri, endpointType);
            }
        };
    }

    @Test
    void testRouteTemplateWithMultipleInstances() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    routeTemplate("pollTemplate")
                            .templateParameter("queue")
                            .from("direct:{{queue}}")
                            .pollEnrich(stubBuilder("seda:{{queue}}"))
                            .to("mock:result");
                }
            });

            TemplatedRouteBuilder.builder(context, "pollTemplate")
                    .routeId("route-a")
                    .parameter("queue", "a")
                    .add();
            TemplatedRouteBuilder.builder(context, "pollTemplate")
                    .routeId("route-b")
                    .parameter("queue", "b")
                    .add();

            context.start();

            var template = context.createProducerTemplate();
            template.sendBody("seda:a", "from-a");
            template.sendBody("seda:b", "from-b");

            assertEquals("from-a", template.requestBody("direct:a", "ignored", String.class));
            assertEquals("from-b", template.requestBody("direct:b", "ignored", String.class));
        }
    }

    @Test
    void testGlobalOnException() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    onException(IllegalStateException.class)
                            .handled(true)
                            .pollEnrich(stubBuilder("seda:fallback"));

                    from("direct:start")
                            .throwException(new IllegalStateException("boom"));
                }
            });

            context.start();

            var template = context.createProducerTemplate();
            template.sendBody("seda:fallback", "recovered");
            assertEquals("recovered", template.requestBody("direct:start", "input", String.class));
        }
    }

    @Test
    void testRouteConfigurationOnException() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteConfigurationBuilder() {
                @Override
                public void configuration() {
                    routeConfiguration("cfg")
                            .onException(IllegalStateException.class)
                            .handled(true)
                            .pollEnrich(stubBuilder("seda:cfg-fallback"));
                }
            });
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start")
                            .routeConfigurationId("cfg")
                            .throwException(new IllegalStateException("boom"));
                }
            });

            context.start();

            var template = context.createProducerTemplate();
            template.sendBody("seda:cfg-fallback", "from-cfg");
            assertEquals("from-cfg", template.requestBody("direct:start", "input", String.class));
        }
    }

    @Test
    void testInterceptFrom() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    interceptFrom("direct:start")
                            .pollEnrich(stubBuilder("seda:intercept"));

                    from("direct:start")
                            .to("mock:result");
                }
            });

            context.start();

            var template = context.createProducerTemplate();
            template.sendBody("seda:intercept", "intercepted");
            assertEquals("intercepted", template.requestBody("direct:start", "original", String.class));
        }
    }

    @Test
    void testAdviceWithWeaveAddLastAndWeaveByToUri() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start")
                            .routeId("adviseMe")
                            .transform(constant("base"));

                    from("direct:replace")
                            .routeId("replaceMe")
                            .pollEnrich(stubBuilder("seda:old"));
                }
            });

            AdviceWith.adviceWith(context, "adviseMe",
                    a -> a.weaveAddLast().pollEnrich(stubBuilder("seda:extra")));
            AdviceWith.adviceWith(context, "replaceMe",
                    a -> a.weaveByToUri("seda:old").replace().transform(constant("replaced")));

            context.start();

            var template = context.createProducerTemplate();
            template.sendBody("seda:extra", "advised");
            assertEquals("advised", template.requestBody("direct:start", "input", String.class));
            assertEquals("replaced", template.requestBody("direct:replace", "input", String.class));
        }
    }

    @Test
    void testAggregationStrategyOverloads() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("myStrategy", CONCAT);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:instance")
                            .pollEnrich(stubBuilder("seda:one"), 1000, CONCAT, false);
                    from("direct:ref")
                            .pollEnrich(stubBuilder("seda:two"), 1000, "myStrategy", false);
                }
            });

            context.start();

            var template = context.createProducerTemplate();
            template.sendBody("seda:one", "enriched1");
            template.sendBody("seda:two", "enriched2");

            assertEquals("body1:enriched1", template.requestBody("direct:instance", "body1", String.class));
            assertEquals("body2:enriched2", template.requestBody("direct:ref", "body2", String.class));
        }
    }

    @Test
    void testDefinitionLabelsCopyAndMutualExclusion() {
        EndpointConsumerBuilder builder = stubBuilder("seda:foo");
        PollEnrichDefinition def = new PollEnrichDefinition();
        def.setEndpointConsumerBuilder(builder);

        assertSame(builder, def.getEndpointConsumerBuilder());
        assertNotNull(def.getExpression());
        assertEquals("simple", def.getExpression().getLanguage());
        assertEquals("seda:foo", def.getExpression().getExpression());
        assertTrue(def.getLabel().contains("seda:foo"));
        assertTrue(def.toString().contains("seda:foo"));

        PollEnrichDefinition copy = def.copyDefinition();
        assertSame(builder, copy.getEndpointConsumerBuilder());
        assertNotNull(copy.getExpression());
        assertEquals("seda:foo", copy.getExpression().getExpression());

        ConstantExpression expr = new ConstantExpression("seda:other");
        def.setExpression(expr);
        assertNull(def.getEndpointConsumerBuilder());
        assertSame(expr, def.getExpression());

        def.setEndpointConsumerBuilder(builder);
        assertSame(builder, def.getEndpointConsumerBuilder());
        assertNotNull(def.getExpression());
        assertEquals("seda:foo", def.getExpression().getExpression());
    }

    @Test
    void testNullBuilderLeavesNoBuilderAndNoExpression() {
        EndpointConsumerBuilder builder = stubBuilder("seda:foo");
        PollEnrichDefinition def = new PollEnrichDefinition();
        def.setEndpointConsumerBuilder(builder);
        assertSame(builder, def.getEndpointConsumerBuilder());
        assertEquals("seda:foo", def.getExpression().getExpression());

        def.setEndpointConsumerBuilder(null);
        assertNull(def.getEndpointConsumerBuilder());
        assertNull(def.getExpression());

        // a null builder also removes an expression that does not come from a builder
        def.setExpression(new ConstantExpression("seda:bar"));
        def.setEndpointConsumerBuilder(null);
        assertNull(def.getExpression());
    }

    @Test
    void testNullBuilderFailsWhenRouteIsCreated() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").pollEnrich((EndpointConsumerBuilder) null).to("mock:result");
                }
            });

            FailedToCreateRouteException e = assertThrows(FailedToCreateRouteException.class, context::start);
            assertTrue(e.getCause().getMessage().startsWith("No expression"),
                    "the route should fail because it has no expression: " + e.getCause());
        }
    }
}
