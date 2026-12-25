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

    private static OpenFeatureComponent component(CamelContext context) {
        return context.getComponent("openfeature", OpenFeatureComponent.class);
    }

    @Test
    void testOptionsOfLaterEndpointApplyWhenEndpointWithoutOptionsStartsFirst() throws Exception {
        try (CamelContext context = startWith("openfeature:checkout?flagKey=disabled-flag",
                "openfeature:checkout?flagKey=enrichment-enabled&deadline=1000&flagsResource=" + FLAGS_RESOURCE)) {
            context.start();
            assertThat(component(context).providerOptions("checkout"))
                    .containsEntry("deadline", "1000")
                    .containsEntry("flagsResource", FLAGS_RESOURCE);
            assertThat(context.createProducerTemplate().requestBody("direct:creator", "ignored")).isEqualTo(false);
            assertThat(context.createProducerTemplate().requestBody("direct:other", "ignored")).isEqualTo(true);
        }
    }

    @Test
    void testOptionsApplyWhenEndpointWithOptionsStartsFirst() throws Exception {
        try (CamelContext context = startWith(
                "openfeature:checkout?flagKey=enrichment-enabled&deadline=1000&flagsResource=" + FLAGS_RESOURCE,
                "openfeature:checkout?flagKey=disabled-flag")) {
            context.start();
            assertThat(component(context).providerOptions("checkout"))
                    .containsEntry("deadline", "1000")
                    .containsEntry("flagsResource", FLAGS_RESOURCE);
            assertThat(context.createProducerTemplate().requestBody("direct:creator", "ignored")).isEqualTo(true);
            assertThat(context.createProducerTemplate().requestBody("direct:other", "ignored")).isEqualTo(false);
        }
    }

    @Test
    void testOptionsOfEndpointsAreCombined() throws Exception {
        try (CamelContext context = startWith("openfeature:checkout?flagKey=disabled-flag&deadline=1000",
                "openfeature:checkout?flagKey=enrichment-enabled&flagsResource=" + FLAGS_RESOURCE)) {
            context.start();
            assertThat(component(context).providerOptions("checkout"))
                    .containsEntry("deadline", "1000")
                    .containsEntry("flagsResource", FLAGS_RESOURCE);
            assertThat(context.createProducerTemplate().requestBody("direct:creator", "ignored")).isEqualTo(false);
            assertThat(context.createProducerTemplate().requestBody("direct:other", "ignored")).isEqualTo(true);
        }
    }

    @Test
    void testOptionsStillApplyAfterRestart() throws Exception {
        try (CamelContext context = startWith("openfeature:checkout?flagKey=disabled-flag",
                "openfeature:checkout?flagKey=enrichment-enabled&deadline=1000&flagsResource=" + FLAGS_RESOURCE)) {
            context.start();
            context.stop();
            context.start();
            assertThat(component(context).providerOptions("checkout"))
                    .containsEntry("deadline", "1000")
                    .containsEntry("flagsResource", FLAGS_RESOURCE);
            assertThat(context.createProducerTemplate().requestBody("direct:creator", "ignored")).isEqualTo(false);
            assertThat(context.createProducerTemplate().requestBody("direct:other", "ignored")).isEqualTo(true);
        }
    }

    @Test
    void testReaddedRouteWithDifferentOptions() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:creator").routeId("creator").to(CREATOR);
                }
            });
            context.start();
            assertThat(component(context).providerOptions("checkout")).containsEntry("host", "flagd-a");
            assertThat(context.createProducerTemplate().requestBody("direct:creator", "ignored")).isEqualTo(true);

            // like a route reload: the last endpoint of the domain is removed, and a route with other options added
            context.getRouteController().stopRoute("creator");
            assertThat(context.removeRoute("creator")).isTrue();
            assertThat(component(context).providerOptions("checkout")).isNull();
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:creator").routeId("creator")
                            .to("openfeature:checkout?flagKey=enrichment-enabled&deadline=4000&flagsResource="
                                + FLAGS_RESOURCE);
                }
            });

            // the new endpoint gets its own options (another deadline, no host), not those of the removed endpoint
            assertThat(component(context).providerOptions("checkout"))
                    .containsEntry("deadline", "4000")
                    .containsEntry("host", null);
            assertThat(context.createProducerTemplate().requestBody("direct:creator", "ignored")).isEqualTo(true);
        }
    }

    private static CamelContext startTwoRoutes(CamelContext context, String a, String b) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").to(a);
                from("direct:b").routeId("b").to(b);
            }
        });
        context.start();
        return context;
    }

    /**
     * Reloads the routes a and b as a route reload does (stop and remove them, then add them again one at a time).
     */
    private static void reload(CamelContext context, String a, String b, boolean bFirst) throws Exception {
        new RouteBuilder() {
            @Override
            public void configure() {
                if (bFirst) {
                    from("direct:b").routeId("b").to(b);
                }
                from("direct:a").routeId("a").to(a);
                if (!bFirst) {
                    from("direct:b").routeId("b").to(b);
                }
            }
        }.updateRoutesToCamelContext(context);
    }

    @Test
    void testReloadWithOptionsInComponentConfigurationInAnyOrder() throws Exception {
        String a = "openfeature:checkout?flagKey=enrichment-enabled";
        String b = "openfeature:checkout?flagKey=disabled-flag";
        try (CamelContext context = new DefaultCamelContext()) {
            component(context).getConfiguration().setFlagsResource(FLAGS_RESOURCE);
            component(context).getConfiguration().setDeadline(1000);
            startTwoRoutes(context, a, b);
            for (boolean bFirst : new boolean[] { true, false }) {
                reload(context, a, b, bFirst);
                assertThat(component(context).providerOptions("checkout"))
                        .containsEntry("deadline", "1000")
                        .containsEntry("flagsResource", FLAGS_RESOURCE);
                assertThat(context.createProducerTemplate().requestBody("direct:a", "ignored")).isEqualTo(true);
                assertThat(context.createProducerTemplate().requestBody("direct:b", "ignored")).isEqualTo(false);
            }
        }
    }

    @Test
    void testReloadWithSameOptionsOnEveryEndpointInAnyOrder() throws Exception {
        String options = "&deadline=1000&flagsResource=" + FLAGS_RESOURCE;
        String a = "openfeature:checkout?flagKey=enrichment-enabled" + options;
        String b = "openfeature:checkout?flagKey=disabled-flag" + options;
        try (CamelContext context = startTwoRoutes(new DefaultCamelContext(), a, b)) {
            for (boolean bFirst : new boolean[] { true, false }) {
                reload(context, a, b, bFirst);
                assertThat(component(context).providerOptions("checkout"))
                        .containsEntry("deadline", "1000")
                        .containsEntry("flagsResource", FLAGS_RESOURCE);
                assertThat(context.createProducerTemplate().requestBody("direct:a", "ignored")).isEqualTo(true);
                assertThat(context.createProducerTemplate().requestBody("direct:b", "ignored")).isEqualTo(false);
            }
        }
    }

    @Test
    void testReloadWithOptionOnlyOnLaterEndpointFails() throws Exception {
        String a = "openfeature:checkout?flagKey=enrichment-enabled&deadline=1000";
        String b = "openfeature:checkout?flagKey=disabled-flag";
        try (CamelContext context = new DefaultCamelContext()) {
            component(context).getConfiguration().setFlagsResource(FLAGS_RESOURCE);
            // at CamelContext start the options of the endpoints of a domain are merged, whichever starts first
            startTwoRoutes(context, a, b);
            assertThat(component(context).providerOptions("checkout")).containsEntry("deadline", "1000");

            // with a first, a creates the provider again
            reload(context, a, b, false);
            assertThat(component(context).providerOptions("checkout")).containsEntry("deadline", "1000");

            // with b first, b creates the provider from its own options, and a then fails (as documented: set the
            // provider options in the component configuration or on every endpoint of the domain)
            assertThatThrownBy(() -> reload(context, a, b, true))
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Domain checkout already uses a provider created with deadline=500; this endpoint sets"
                                + " deadline=1000. Use another domain for a different provider.");
        }
    }

    @Test
    void testReloadWithoutProviderOnFirstEndpointFails() throws Exception {
        String a = "openfeature:checkout?flagKey=enrichment-enabled&deadline=1000&flagsResource=" + FLAGS_RESOURCE;
        String b = "openfeature:checkout?flagKey=disabled-flag";
        try (CamelContext context = startTwoRoutes(new DefaultCamelContext(), a, b)) {
            // b, added first, sets no provider options, and there is no component configuration or flags bean
            assertThatThrownBy(() -> reload(context, a, b, true))
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("No provider found for domain checkout. Set a provider bean reference");
        }
    }

    @Test
    void testReloadWithLanguage() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            RouteBuilder routes = new RouteBuilder() {
                @Override
                public void configure() {
                    // the endpoint of the language (openfeature:flags, without provider options) is not an endpoint
                    // of its route, so it stays when the routes are reloaded, and keeps the provider of the domain
                    from("direct:language").routeId("language")
                            .filter().language("openfeature", "enrichment-enabled")
                            .setBody(constant("enabled"));
                    from("direct:endpoint").routeId("endpoint")
                            .to("openfeature:flags?flagKey=enrichment-enabled&deadline=5000&flagsResource="
                                + FLAGS_RESOURCE);
                }
            };
            context.addRoutes(routes);
            context.start();

            routes.updateRoutesToCamelContext(context);
            assertThat(component(context).providerOptions("flags"))
                    .containsEntry("deadline", "5000")
                    .containsEntry("flagsResource", FLAGS_RESOURCE);
            assertThat(context.createProducerTemplate().requestBody("direct:language", "ignored")).isEqualTo("enabled");
            assertThat(context.createProducerTemplate().requestBody("direct:endpoint", "ignored")).isEqualTo(true);
        }
    }

    @Test
    void testDynamicEndpointAfterReloadWithDifferentOptionFails() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            RouteBuilder routes = new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:a").routeId("a")
                            .to("openfeature:checkout?flagKey=enrichment-enabled&flagsResource=" + FLAGS_RESOURCE);
                    from("direct:dynamic").routeId("dynamic")
                            .toD("openfeature:checkout?flagKey=enrichment-enabled&deadline=${header.deadline}");
                }
            };
            context.addRoutes(routes);
            context.start();
            routes.updateRoutesToCamelContext(context);

            // a toD endpoint is checked against the provider of the domain, after a reload as before
            assertThatThrownBy(() -> context.createProducerTemplate().requestBodyAndHeader("direct:dynamic", "ignored",
                    "deadline", "2000"))
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Domain checkout already uses a provider created with deadline=500; this endpoint sets"
                                + " deadline=2000. Use another domain for a different provider.");
            assertThat(context.createProducerTemplate().requestBodyAndHeader("direct:dynamic", "ignored", "deadline",
                    "500")).isEqualTo(true);
            assertThat(context.createProducerTemplate().requestBody("direct:a", "ignored")).isEqualTo(true);
        }
    }

    @Test
    void testEndpointsWithEqualUrisKeepTheProvider() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:static").to(CREATOR);
                    // cacheSize -1: a prototype endpoint for each exchange, stopped after it
                    from("direct:dynamic").toD("${header.uri}", -1);
                }
            });
            context.start();
            assertThat(context.createProducerTemplate().requestBody("direct:static", "ignored")).isEqualTo(true);

            // a prototype endpoint with the uri of the static endpoint
            assertThat(context.createProducerTemplate().requestBodyAndHeader("direct:dynamic", "ignored", "uri", CREATOR))
                    .isEqualTo(true);
            assertThat(component(context).providerOptions("checkout")).isNotNull();
            assertThat(context.createProducerTemplate().requestBody("direct:static", "ignored")).isEqualTo(true);

            // another endpoint instance with the same uri, started and stopped
            OpenFeatureEndpoint other = (OpenFeatureEndpoint) component(context).createEndpoint(CREATOR);
            assertThat(other).isNotSameAs(context.getEndpoint(CREATOR));
            other.start();
            other.stop();
            assertThat(component(context).providerOptions("checkout")).containsEntry("host", "flagd-a");
            assertThat(context.createProducerTemplate().requestBody("direct:static", "ignored")).isEqualTo(true);
        }
    }

    @Test
    void testDifferentHostFailsAtEndpointCreation() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getEndpoint("openfeature:checkout?flagKey=a&host=flagd-a");
            assertThatThrownBy(() -> context.getEndpoint("openfeature:checkout?flagKey=b&host=flagd-b"))
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Domain checkout: another endpoint of the domain sets host=flagd-a, and this endpoint"
                                + " sets host=flagd-b. The endpoints of a domain share one provider: use another domain"
                                + " for a different provider.");
        }
    }

    @Test
    void testDifferentHostFailsAtEndpointCreationInOtherOrder() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getEndpoint("openfeature:checkout?flagKey=b&host=flagd-b");
            assertThatThrownBy(() -> context.getEndpoint("openfeature:checkout?flagKey=a&host=flagd-a"))
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("another endpoint of the domain sets host=flagd-b, and this endpoint sets"
                                          + " host=flagd-a");
        }
    }

    @Test
    void testDifferentHostInRoutesFailsOnStart() throws Exception {
        try (CamelContext context = startWith(CREATOR, "openfeature:checkout?flagKey=enrichment-enabled&host=flagd-b")) {
            assertThatThrownBy(context::start)
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Domain checkout: another endpoint of the domain sets host=flagd-a, and this"
                                          + " endpoint sets host=flagd-b");
        }
    }

    @Test
    void testDynamicEndpointWithDifferentOptionFails() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:creator").to(CREATOR);
                    from("direct:dynamic").toD("openfeature:checkout?flagKey=enrichment-enabled&host=${header.host}");
                }
            });
            context.start();
            assertThat(context.createProducerTemplate().requestBody("direct:creator", "ignored")).isEqualTo(true);
            // the same value is fine
            assertThat(context.createProducerTemplate().requestBodyAndHeader("direct:dynamic", "ignored", "host",
                    "flagd-a")).isEqualTo(true);
            assertThatThrownBy(() -> context.createProducerTemplate().requestBodyAndHeader("direct:dynamic", "ignored",
                    "host", "flagd-b"))
                    .rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Domain checkout already uses a provider created with host=flagd-a; this endpoint sets"
                                + " host=flagd-b. Use another domain for a different provider.");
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
                    .hasMessageContaining("another endpoint of the domain sets flags=(inline flag definitions), and this"
                                          + " endpoint sets flags=(other inline flag definitions)")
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
                    // the endpoint of the language (openfeature:flags, without provider options) starts first
                    from("direct:language")
                            .filter().language("openfeature", "enrichment-enabled")
                            .setBody(constant("enabled"));
                    from("direct:endpoint")
                            .to("openfeature:flags?flagKey=enrichment-enabled&deadline=5000&flagsResource="
                                + FLAGS_RESOURCE);
                }
            });
            context.start();
            assertThat(component(context).providerOptions("flags")).containsEntry("deadline", "5000");
            assertThat(context.createProducerTemplate().requestBody("direct:endpoint", "ignored")).isEqualTo(true);
            assertThat(context.createProducerTemplate().requestBody("direct:language", "ignored")).isEqualTo("enabled");
        }
    }
}
