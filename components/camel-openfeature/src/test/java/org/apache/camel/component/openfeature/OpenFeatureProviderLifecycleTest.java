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
package org.apache.camel.component.openfeature;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.providers.memory.Flag;
import dev.openfeature.sdk.providers.memory.InMemoryProvider;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpenFeatureProviderLifecycleTest {

    private static final class CountingProvider extends InMemoryProvider {
        private final AtomicInteger initialized = new AtomicInteger();
        private final AtomicInteger shutdown = new AtomicInteger();

        CountingProvider() {
            super(Map.of("feature-x", Flag.<Boolean> builder()
                    .variant("on", true)
                    .variant("off", false)
                    .defaultVariant("on")
                    .build()));
        }

        @Override
        public void initialize(EvaluationContext evaluationContext) throws Exception {
            initialized.incrementAndGet();
            super.initialize(evaluationContext);
        }

        @Override
        public void shutdown() {
            shutdown.incrementAndGet();
            super.shutdown();
        }
    }

    @Test
    void testStopDoesNotShutDownProviderBean() throws Exception {
        CountingProvider provider = new CountingProvider();
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("flags", provider);
            context.getRegistry().bind("myProvider", provider);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:default").to("openfeature:flags?flagKey=feature-x");
                    from("direct:explicit").to("openfeature:other?flagKey=feature-x&provider=#myProvider");
                }
            });
            context.start();

            ProducerTemplate template = context.createProducerTemplate();
            assertThat(template.requestBody("direct:default", "ignored")).isEqualTo(true);
            assertThat(template.requestBody("direct:explicit", "ignored")).isEqualTo(true);
            // two domains share one bean, which is initialized once
            assertThat(provider.initialized).hasValue(1);

            context.stop();
            assertThat(provider.shutdown).hasValue(0);

            // the same bean works when the CamelContext starts again (the registry of a stopped CamelContext
            // is cleared, while the bean of a DI container lives on, so bind it again)
            context.getRegistry().bind("flags", provider);
            context.getRegistry().bind("myProvider", provider);
            context.start();
            template = context.createProducerTemplate();
            assertThat(template.requestBody("direct:default", "ignored")).isEqualTo(true);
            assertThat(template.requestBody("direct:explicit", "ignored")).isEqualTo(true);

            context.stop();
            assertThat(provider.shutdown).hasValue(0);
        }
    }

    @Test
    void testRemovingLastRouteOfDomainDoesNotShutDownProviderBean() throws Exception {
        CountingProvider provider = new CountingProvider();
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("myProvider", provider);
            RouteBuilder routes = new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:explicit").routeId("explicit")
                            .to("openfeature:beans?flagKey=feature-x&provider=#myProvider");
                }
            };
            context.addRoutes(routes);
            context.start();
            assertThat(context.createProducerTemplate().requestBody("direct:explicit", "ignored")).isEqualTo(true);

            // like a route reload: the last endpoint of the domain is removed, and added again
            routes.updateRoutesToCamelContext(context);
            assertThat(provider.shutdown).hasValue(0);
            assertThat(context.createProducerTemplate().requestBody("direct:explicit", "ignored")).isEqualTo(true);

            context.getRouteController().stopRoute("explicit");
            context.removeRoute("explicit");
            assertThat(provider.shutdown).hasValue(0);
        }
    }

    @Test
    void testComponentRestartWithSameProviderBean() throws Exception {
        CountingProvider provider = new CountingProvider();
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            OpenFeatureComponent component = context.getComponent("openfeature", OpenFeatureComponent.class);

            component.acquireOrRegister("restart", Map.of(),
                    options -> new OpenFeatureComponent.ProviderRegistration(provider, false));
            component.stop();
            assertThat(provider.shutdown).hasValue(0);

            component.start();
            assertThat(component.acquireOrRegister("restart", Map.of(),
                    options -> new OpenFeatureComponent.ProviderRegistration(provider, false))
                    .getBooleanValue("feature-x", false)).isTrue();
            component.stop();
            assertThat(provider.initialized).hasValue(2);
            assertThat(provider.shutdown).hasValue(0);
        }
    }

    @Test
    void testStopShutsDownProviderCreatedByCamel() throws Exception {
        CountingProvider created = new CountingProvider();
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            OpenFeatureComponent component = context.getComponent("openfeature", OpenFeatureComponent.class);

            component.acquireOrRegister("created", Map.of(),
                    options -> new OpenFeatureComponent.ProviderRegistration(created, true));
            component.stop();
            assertThat(created.shutdown.get()).isPositive();
        }
    }
}
