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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

            // the bean is still usable when the CamelContext starts again (the registry of a stopped CamelContext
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
    void testDeadlineMustBePositiveForFlagdProvider() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start")
                            .to("openfeature:zero?flagKey=enrichment-enabled&deadline=0"
                                + "&flagsResource=classpath:openfeature/flags.json");
                }
            });
            assertThatThrownBy(context::start)
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("deadline must be greater than 0");
        }
    }

    @Test
    void testDeadlineNotUsedByProviderBean() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("flags", new CountingProvider());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").to("openfeature:flags?flagKey=feature-x&deadline=0");
                }
            });
            context.start();
            assertThat(context.createProducerTemplate().requestBody("direct:start", "ignored")).isEqualTo(true);
        }
    }
}
