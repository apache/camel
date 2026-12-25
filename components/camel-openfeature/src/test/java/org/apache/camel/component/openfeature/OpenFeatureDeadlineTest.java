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

import dev.openfeature.sdk.providers.memory.Flag;
import dev.openfeature.sdk.providers.memory.InMemoryProvider;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenFeatureDeadlineTest {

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
            context.getRegistry().bind("flags", new InMemoryProvider(
                    Map.of("feature-x", Flag.<Boolean> builder()
                            .variant("on", true)
                            .variant("off", false)
                            .defaultVariant("on")
                            .build())));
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
