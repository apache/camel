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
package org.apache.camel.processor.interceptor;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.model.InterceptDefinition;
import org.apache.camel.model.InterceptFromDefinition;
import org.apache.camel.model.InterceptSendToEndpointDefinition;
import org.apache.camel.model.OnCompletionDefinition;
import org.apache.camel.model.OnExceptionDefinition;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.RouteConfigurationDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.TransactedDefinition;
import org.apache.camel.spi.Policy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AdviceWith prepares the advised route again. The definitions that the first prepare merged into the route (from the
 * route configurations and the RouteBuilder) must be in the route once, and run once.
 */
public class AdviceWithRouteConfigurationTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testRouteConfigurationStarted() throws Exception {
        context.start();
        context.addRoutesConfigurations(createRouteConfiguration());
        context.addRoutes(createRoute());

        RouteDefinition merged = advice();
        assertMergedOnce(merged);
        // the intercept stays in the outputs when the route is created (CAMEL-28100)
        assertThat(count(merged, InterceptDefinition.class)).isOne();
        assertThat(merged.getContextScopedIntercepts()).hasSize(1);
        assertThat(merged.getContextScopedOnCompletions()).hasSize(1);
        assertThat(merged.getAppliedRouteConfigurationIds()).containsExactly("myConfig");

        assertRunsOnce();
    }

    @Test
    public void testRouteConfigurationNotStarted() throws Exception {
        context.addRoutesConfigurations(createRouteConfiguration());
        context.addRoutes(createRoute());

        RouteDefinition merged = advice();
        assertMergedOnce(merged);
        assertThat(count(merged, InterceptDefinition.class)).isOne();
        assertThat(merged.getContextScopedIntercepts()).hasSize(1);
        assertThat(merged.getContextScopedOnCompletions()).hasSize(1);
        assertThat(merged.getAppliedRouteConfigurationIds()).containsExactly("myConfig");

        context.start();
        assertRunsOnce();
    }

    @Test
    public void testRouteBuilderStarted() throws Exception {
        context.start();
        context.addRoutes(createRouteWithBuilderLevelDefinitions());

        RouteDefinition merged = advice();
        assertMergedOnce(merged);

        assertRunsOnceWithoutIntercept();
    }

    @Test
    public void testRouteBuilderNotStarted() throws Exception {
        context.addRoutes(createRouteWithBuilderLevelDefinitions());

        RouteDefinition merged = advice();
        assertMergedOnce(merged);

        context.start();
        assertRunsOnceWithoutIntercept();
    }

    @Test
    public void testTransactedRouteConfiguration() throws Exception {
        context.getRegistry().bind("myPolicy", new MyDummyPolicy());
        context.start();
        context.addRoutesConfigurations(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("myConfig").onException(IllegalArgumentException.class).handled(true).to("mock:error");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("foo").routeConfigurationId("myConfig")
                        .setBody(simple("${body}-a"))
                        .transacted("myPolicy")
                        .setBody(simple("${body}-b"))
                        .to("mock:result");
            }
        });

        RouteDefinition merged = advice();
        assertThat(count(merged, OnExceptionDefinition.class)).isOne();
        assertThat(merged.getOutputs()).hasSize(2);
        TransactedDefinition transacted = (TransactedDefinition) merged.getOutputs().get(1);
        // the advice, the two setBody and the to
        assertThat(transacted.getOutputs()).hasSize(4);

        getMockEndpoint("mock:advice").expectedMessageCount(1);
        getMockEndpoint("mock:result").expectedBodiesReceived("x-a-b");
        getMockEndpoint("mock:error").expectedMessageCount(0);
        template.sendBody("direct:start", "x");
        assertMockEndpointsSatisfied();
    }

    private RouteDefinition advice() throws Exception {
        return AdviceWith.adviceWith(context, "foo", a -> a.weaveAddFirst().to("mock:advice"));
    }

    private static void assertMergedOnce(RouteDefinition merged) {
        assertThat(count(merged, OnExceptionDefinition.class)).isOne();
        assertThat(count(merged, OnCompletionDefinition.class)).isOne();
        assertThat(count(merged, InterceptFromDefinition.class)).isOne();
        assertThat(count(merged, InterceptSendToEndpointDefinition.class)).isOne();
    }

    private static long count(RouteDefinition route, Class<? extends ProcessorDefinition<?>> type) {
        // exact type, as InterceptFromDefinition extends InterceptDefinition
        return route.getOutputs().stream().filter(o -> o.getClass() == type).count();
    }

    private void assertRunsOnce() throws Exception {
        // the same count as the route written with the mock:advice step, without adviceWith: the intercept runs before
        // each step of the main route path, not the steps of the interceptFrom, interceptSendToEndpoint, onException and
        // onCompletion (CAMEL-28100): to, filter and the advice step for Hello World, and also throwException for Kaboom
        getMockEndpoint("mock:intercept").expectedMessageCount(7);
        assertRunsOnceWithoutIntercept();
    }

    private void assertRunsOnceWithoutIntercept() throws Exception {
        getMockEndpoint("mock:advice").expectedMessageCount(2);
        getMockEndpoint("mock:result").expectedMessageCount(2);
        getMockEndpoint("mock:interceptFrom").expectedMessageCount(2);
        getMockEndpoint("mock:interceptSendTo").expectedMessageCount(2);
        getMockEndpoint("mock:error").expectedBodiesReceived("Kaboom");
        getMockEndpoint("mock:done").expectedMessageCount(2);

        template.sendBody("direct:start", "Hello World");
        template.sendBody("direct:start", "Kaboom");

        assertMockEndpointsSatisfied();
    }

    private static RouteConfigurationBuilder createRouteConfiguration() {
        return new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                RouteConfigurationDefinition cfg = routeConfiguration("myConfig");
                cfg.onException(IllegalArgumentException.class).handled(true).to("mock:error");
                cfg.onCompletion().to("mock:done");
                cfg.interceptFrom("direct:start").to("mock:interceptFrom");
                cfg.interceptSendToEndpoint("mock:result").to("mock:interceptSendTo");
                cfg.intercept().to("mock:intercept");
            }
        };
    }

    private static RouteBuilder createRoute() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("foo").routeConfigurationId("myConfig")
                        .to("mock:result")
                        .filter(body().isEqualTo("Kaboom"))
                        .throwException(new IllegalArgumentException("Forced"));
            }
        };
    }

    private static RouteBuilder createRouteWithBuilderLevelDefinitions() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                onException(IllegalArgumentException.class).handled(true).to("mock:error");
                onCompletion().to("mock:done");
                interceptFrom("direct:start").to("mock:interceptFrom");
                interceptSendToEndpoint("mock:result").to("mock:interceptSendTo");

                from("direct:start").routeId("foo")
                        .to("mock:result")
                        .filter(body().isEqualTo("Kaboom"))
                        .throwException(new IllegalArgumentException("Forced"));
            }
        };
    }

    private static final class MyDummyPolicy implements Policy {

        @Override
        public void beforeWrap(Route route, NamedNode definition) {
            // noop
        }

        @Override
        public Processor wrap(Route route, Processor processor) {
            return processor;
        }
    }
}
