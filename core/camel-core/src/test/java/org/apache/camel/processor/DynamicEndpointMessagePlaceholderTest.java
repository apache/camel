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

import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Header;
import org.apache.camel.builder.AggregationStrategies;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.seda.SedaEndpoint;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The dynamic-uri EIPs {@code toD} and {@code enrich} resolve property placeholders ({@code {{...}}}) once, at build
 * time, on the endpoint uri written in the route (via ToDynamicReifier/EnrichReifier). A {@code {{...}}} token that
 * only appears in the per-message evaluated recipient (e.g. from a header) is therefore treated as a literal endpoint
 * uri and not re-expanded. See CAMEL-24282.
 * <p/>
 * CAMEL-25810 extends the same treatment to {@code recipientList}, {@code routingSlip} and {@code dynamicRouter}, which
 * share {@code ProcessorHelper.prepareRecipient}. {@code pollEnrich} reaches the same result through its own
 * {@code PollEnricher.prepareRecipient} (aligned earlier by CAMEL-24414 / CAMEL-27160), not through the shared helper.
 * A placeholder written in the route is still resolved for these EIPs, at build time, by the model - see
 * {@link #recipientListPlaceholderInRouteTextIsResolved()}, {@link #routingSlipPlaceholderInRouteTextIsResolved()} and
 * {@link #dynamicRouterPlaceholderInRouteTextIsResolved()}, which is why aligning the per-message recipient does not
 * take the legitimate pattern away.
 */
class DynamicEndpointMessagePlaceholderTest extends ContextTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        Properties prop = new Properties();
        prop.setProperty("secretTarget", "resolved");
        context.getPropertiesComponent().setInitialProperties(prop);
        return context;
    }

    @Test
    void toDPlaceholderInHeaderNotResolved() throws Exception {
        getMockEndpoint("mock:resolved").expectedMessageCount(0);
        getMockEndpoint("mock:done").expectedMessageCount(1);

        template.sendBodyAndHeader("direct:tod", "Hello", "target", "mock:{{secretTarget}}");

        assertMockEndpointsSatisfied();
    }

    @Test
    void enrichPlaceholderInHeaderNotResolved() throws Exception {
        getMockEndpoint("mock:resolved").expectedMessageCount(0);
        getMockEndpoint("mock:done").expectedMessageCount(1);

        template.sendBodyAndHeader("direct:en", "Hello", "target", "mock:{{secretTarget}}");

        assertMockEndpointsSatisfied();
    }

    @Test
    void recipientListPlaceholderInHeaderNotResolved() throws Exception {
        getMockEndpoint("mock:resolved").expectedMessageCount(0);
        getMockEndpoint("mock:done").expectedMessageCount(1);

        template.sendBodyAndHeader("direct:rl", "Hello", "target", "mock:{{secretTarget}}");

        assertMockEndpointsSatisfied();
    }

    @Test
    void recipientListPlaceholderInRouteTextIsResolved() throws Exception {
        // the legitimate pattern: a placeholder written in the route is resolved at build time by the model,
        // independently of the per-message path, so aligning recipientList does not remove it
        getMockEndpoint("mock:resolved").expectedMessageCount(1);

        template.sendBody("direct:rlConstant", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    void routingSlipPlaceholderInRouteTextIsResolved() throws Exception {
        // a placeholder written in the route is resolved at build time, independently of the per-message path
        getMockEndpoint("mock:resolved").expectedMessageCount(1);

        template.sendBody("direct:rsConstant", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    void dynamicRouterPlaceholderInRouteTextIsResolved() throws Exception {
        // the dynamic router evaluates its slip expression on each hop; a placeholder in that route text is resolved at
        // build time, so the first hop routes to mock:resolved and the second returns null to stop
        getMockEndpoint("mock:resolved").expectedMessageCount(1);

        template.sendBody("direct:drConstant", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    void routingSlipPlaceholderInHeaderNotResolved() throws Exception {
        getMockEndpoint("mock:resolved").expectedMessageCount(0);
        getMockEndpoint("mock:done").expectedMessageCount(1);

        template.sendBodyAndHeader("direct:rs", "Hello", "target", "mock:{{secretTarget}}");

        assertMockEndpointsSatisfied();
    }

    @Test
    void dynamicRouterPlaceholderInHeaderNotResolved() throws Exception {
        // dynamicRouter extends routingSlip, sharing the same runtime recipient path
        getMockEndpoint("mock:resolved").expectedMessageCount(0);

        template.sendBodyAndHeader("direct:dr", "Hello", "target", "mock:{{secretTarget}}");

        assertMockEndpointsSatisfied();
        // the recipient is kept literal, so an endpoint with the placeholder token verbatim is what got the message
        assertThat(context.getEndpoints()).extracting(Endpoint::getEndpointUri)
                .anyMatch(uri -> uri.startsWith("mock:") && uri.contains("secretTarget"));
    }

    @Test
    void pollEnrichPlaceholderInHeaderNotResolved() throws Exception {
        // CAMEL-24282 deferred aligning pollEnrich to a follow-up; this is that follow-up
        template.sendBody("seda:resolved", "SEED");
        getMockEndpoint("mock:done").expectedMessageCount(1);

        template.sendBodyAndHeader("direct:pe", "trigger", "target", "seda:{{secretTarget}}");

        assertMockEndpointsSatisfied();
        // not resolved -> pollEnrich polled the literal seda:{{secretTarget}} and left the seed untouched
        SedaEndpoint seda = context.getEndpoint("seda:resolved", SedaEndpoint.class);
        assertThat(seda.getQueue()).hasSize(1);
    }

    @Test
    void pollEnrichOptimisedPlaceholderInHeaderNotResolved() throws Exception {
        // the file component polls through its PollDynamicAware, which takes the evaluated uri as it is
        getMockEndpoint("mock:done").expectedMessageCount(1);

        template.sendBodyAndHeader("direct:peFile", "trigger", "dir", "{{secretTarget}}");

        assertMockEndpointsSatisfied();
        assertThat(context.getEndpoints()).extracting(Endpoint::getEndpointUri)
                .filteredOn(uri -> uri.startsWith("file:"))
                .isNotEmpty()
                .noneMatch(uri -> uri.contains("resolved"));
    }

    @Test
    void pollEnrichOptimisedPlaceholderInRouteTextIsResolved() throws Exception {
        getMockEndpoint("mock:done").expectedMessageCount(1);

        template.sendBodyAndHeader("direct:peFileRoute", "trigger", "dir", "probe");

        assertMockEndpointsSatisfied();
        assertThat(context.getEndpoints()).extracting(Endpoint::getEndpointUri)
                .anyMatch(uri -> uri.startsWith("file:") && uri.contains("resolved"));
    }

    @Test
    void placeholderInStaticTemplateIsResolved() throws Exception {
        // control: a placeholder written in the route template itself is still resolved at build time
        getMockEndpoint("mock:resolved").expectedMessageCount(1);

        template.sendBody("direct:staticTemplate", "Hello");

        assertMockEndpointsSatisfied();
    }

    /**
     * Dynamic router bean: routes to the header-supplied recipient on the first hop, then stops.
     */
    public String route(@Header("target") String target, @Header(Exchange.SLIP_ENDPOINT) String previous) {
        return previous == null ? target : null;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:tod").toD("${header.target}").to("mock:done");
                from("direct:en").enrich().simple("${header.target}")
                        .aggregationStrategy(AggregationStrategies.useOriginal()).to("mock:done");
                from("direct:rl").recipientList(header("target")).to("mock:done");
                from("direct:rlConstant").recipientList(constant("mock:{{secretTarget}}"));
                from("direct:rs").routingSlip(header("target")).to("mock:done");
                from("direct:rsConstant").routingSlip(constant("mock:{{secretTarget}}"));
                from("direct:dr").dynamicRouter(method(DynamicEndpointMessagePlaceholderTest.this, "route"));
                from("direct:drConstant")
                        .dynamicRouter(
                                simple("${exchangeProperty.CamelSlipEndpoint == null ? 'mock:{{secretTarget}}' : null}"));
                from("direct:pe").pollEnrich().simple("${header.target}").timeout(2000).end().to("mock:done");
                from("direct:staticTemplate").toD("mock:{{secretTarget}}");
                from("direct:peFile").pollEnrich().simple("file:" + testDirectory() + "/${header.dir}?initialDelay=0")
                        .timeout(100).end().to("mock:done");
                from("direct:peFileRoute")
                        .pollEnrich().simple("file:" + testDirectory() + "/{{secretTarget}}/${header.dir}?initialDelay=0")
                        .timeout(100).end().to("mock:done");
            }
        };
    }
}
