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

class OpenFeatureDomainProviderOptionsTest {

    private static final String FLAGS_RESOURCE = "classpath:openfeature/flags.json";
    // the in-process (file-based) provider waits deadline * 2 ms for initialization
    private static final String CREATOR = "openfeature:checkout?flagKey=enrichment-enabled&flagsResource=" + FLAGS_RESOURCE
                                          + "&deadline=5000&host=flagd-a";

    private static CamelContext startWith(String creator, String other) throws Exception {
        CamelContext context = new DefaultCamelContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:creator").to(creator);
                from("direct:other").to(other);
            }
        });
        return context;
    }

    @Test
    void testDifferentHostFails() throws Exception {
        try (CamelContext context = startWith(CREATOR, "openfeature:checkout?flagKey=enrichment-enabled&host=flagd-b")) {
            assertThatThrownBy(context::start)
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Domain checkout already uses a provider created with host=flagd-a; this endpoint sets"
                                + " host=flagd-b. Use another domain for a different provider.");
        }
    }

    @Test
    void testOptionNotSetOnCreatorFails() throws Exception {
        try (CamelContext context
                = startWith(CREATOR, "openfeature:checkout?flagKey=enrichment-enabled&certPath=/etc/ca.pem")) {
            assertThatThrownBy(context::start)
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("created with certPath=(not set); this endpoint sets certPath=/etc/ca.pem");
        }
    }

    @Test
    void testInlineFlagsAreNotShown() throws Exception {
        String flagsA = "{\"flags\":{\"a\":{\"state\":\"ENABLED\",\"variants\":{\"on\":true},\"defaultVariant\":\"on\"}}}";
        String flagsB = "{\"flags\":{\"b\":{\"state\":\"ENABLED\",\"variants\":{\"on\":true},\"defaultVariant\":\"on\"}}}";
        try (CamelContext context = startWith("openfeature:inline?flagKey=a&deadline=5000&flags=" + flagsA,
                "openfeature:inline?flagKey=b&deadline=5000&flags=" + flagsB)) {
            assertThatThrownBy(context::start)
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("created with flags=(inline flag definitions); this endpoint sets"
                                          + " flags=(other inline flag definitions)")
                    .message().doesNotContain("variants");
        }
    }

    @Test
    void testSameValuesShareProvider() throws Exception {
        try (CamelContext context = startWith(CREATOR,
                "openfeature:checkout?flagKey=disabled-flag&deadline=5000&host=flagd-a&port=8013&flagsResource="
                                                       + FLAGS_RESOURCE)) {
            context.start();
            assertThat(context.createProducerTemplate().requestBody("direct:creator", "ignored")).isEqualTo(true);
            assertThat(context.createProducerTemplate().requestBody("direct:other", "ignored")).isEqualTo(false);
        }
    }

    @Test
    void testNoProviderOptionsSharesProvider() throws Exception {
        try (CamelContext context = startWith(CREATOR, "openfeature:checkout?flagKey=disabled-flag")) {
            context.start();
            assertThat(context.createProducerTemplate().requestBody("direct:creator", "ignored")).isEqualTo(true);
            assertThat(context.createProducerTemplate().requestBody("direct:other", "ignored")).isEqualTo(false);
        }
    }

    @Test
    void testExplicitDefaultProviderBeanSharesProvider() throws Exception {
        try (CamelContext context = startWith("openfeature:beans?flagKey=feature-x",
                "openfeature:beans?flagKey=feature-x&provider=#flags")) {
            context.getRegistry().bind("flags", new InMemoryProvider(
                    Map.of("feature-x", Flag.<Boolean> builder()
                            .variant("on", true)
                            .variant("off", false)
                            .defaultVariant("on")
                            .build())));
            context.start();
            assertThat(context.createProducerTemplate().requestBody("direct:other", "ignored")).isEqualTo(true);
        }
    }

    @Test
    void testLanguageNextToEndpointWithProviderOptions() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:endpoint")
                            .to("openfeature:flags?flagKey=enrichment-enabled&deadline=5000&flagsResource="
                                + FLAGS_RESOURCE);
                    from("direct:language")
                            .filter().language("openfeature", "enrichment-enabled")
                            .setBody(constant("enabled"));
                }
            });
            context.start();
            assertThat(context.createProducerTemplate().requestBody("direct:endpoint", "ignored")).isEqualTo(true);
            assertThat(context.createProducerTemplate().requestBody("direct:language", "ignored")).isEqualTo("enabled");
        }
    }
}
