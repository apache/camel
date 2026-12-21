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

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.engine.DefaultEndpointRegistry;
import org.apache.camel.spi.EndpointRegistry;
import org.apache.camel.spi.NormalizedEndpointUri;
import org.apache.camel.support.NormalizedUri;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The recipient list, routing slip and dynamic router reuse the normalized form of a recipient uri that comes back,
 * instead of normalizing it again on every exchange (CAMEL-26899).
 */
class DynamicRecipientUriCacheTest extends ContextTestSupport {

    private static final String ORDERS = "mock:orders?retainLast=5";
    private static final String AUDIT = "mock:audit";

    private final List<NormalizedUri> lookups = new CopyOnWriteArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = new DefaultCamelContext(createCamelRegistry()) {
            @Override
            protected EndpointRegistry createEndpointRegistry(Map<NormalizedEndpointUri, Endpoint> endpoints) {
                return new DefaultEndpointRegistry(getCamelContextReference(), endpoints) {
                    @Override
                    public Endpoint get(Object key) {
                        // observe the key of each lookup of a recipient computed from the message
                        if (key instanceof NormalizedUri uri && uri.isLiteralOptionBinding()) {
                            lookups.add(uri);
                        }
                        return super.get(key);
                    }
                };
            }
        };
        context.getRegistry().bind("router", new StepRouter());
        return context;
    }

    @Test
    void recipientListReusesTheUrisOfSeveralRecipients() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(3);
        getMockEndpoint(AUDIT).expectedMessageCount(3);

        template.sendBodyAndHeader("direct:recipientList", "first", "targets", ORDERS + "," + AUDIT);
        NormalizedUri orders = lastLookup(ORDERS);
        NormalizedUri audit = lastLookup(AUDIT);
        template.sendBodyAndHeader("direct:recipientList", "second", "targets", ORDERS + "," + AUDIT);
        assertSame(orders, lastLookup(ORDERS));
        assertSame(audit, lastLookup(AUDIT));
        // the recipients are trimmed before the lookup
        template.sendBodyAndHeader("direct:recipientList", "third", "targets", " " + AUDIT + " , " + ORDERS + " ");
        assertSame(orders, lastLookup(ORDERS));
        assertSame(audit, lastLookup(AUDIT));

        assertMockEndpointsSatisfied();
    }

    @Test
    void recipientListReusesTheUrisOfParallelRecipientsWithStreamCache() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(2);
        getMockEndpoint(AUDIT).expectedMessageCount(2);

        // the recipients are read before any is sent, as the stream cache body is copied for each of them
        template.sendBodyAndHeader("direct:parallel", streamOf("first"), "targets", ORDERS + "," + AUDIT);
        NormalizedUri orders = lastLookup(ORDERS);
        NormalizedUri audit = lastLookup(AUDIT);
        template.sendBodyAndHeader("direct:parallel", streamOf("second"), "targets", ORDERS + "," + AUDIT);
        assertSame(orders, lastLookup(ORDERS));
        assertSame(audit, lastLookup(AUDIT));

        assertMockEndpointsSatisfied();
    }

    @Test
    void routingSlipReusesTheUrisOfItsSteps() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(2);
        getMockEndpoint(AUDIT).expectedMessageCount(2);

        template.sendBodyAndHeader("direct:routingSlip", "first", "slip", ORDERS + "," + AUDIT);
        NormalizedUri orders = lastLookup(ORDERS);
        NormalizedUri audit = lastLookup(AUDIT);
        template.sendBodyAndHeader("direct:routingSlip", "second", "slip", ORDERS + "," + AUDIT);
        assertSame(orders, lastLookup(ORDERS));
        assertSame(audit, lastLookup(AUDIT));

        assertMockEndpointsSatisfied();
    }

    @Test
    void routingSlipReusesTheUrisOfStepsAfterAnAsynchronousStep() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(2);
        getMockEndpoint(AUDIT).expectedMessageCount(2);

        // the steps after the seda step continue on another thread, in the callback of the asynchronous step
        String slip = "seda:async?timeout=20000," + ORDERS + "," + AUDIT;
        template.requestBodyAndHeader("direct:routingSlip", "first", "slip", slip);
        NormalizedUri orders = lastLookup(ORDERS);
        NormalizedUri audit = lastLookup(AUDIT);
        template.requestBodyAndHeader("direct:routingSlip", "second", "slip", slip);
        assertSame(orders, lastLookup(ORDERS));
        assertSame(audit, lastLookup(AUDIT));

        assertMockEndpointsSatisfied();
    }

    @Test
    void dynamicRouterReusesTheUrisOfItsSteps() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(2);
        getMockEndpoint(AUDIT).expectedMessageCount(2);

        template.sendBody("direct:dynamicRouter", "first");
        NormalizedUri orders = lastLookup(ORDERS);
        NormalizedUri audit = lastLookup(AUDIT);
        template.sendBody("direct:dynamicRouter", "second");
        assertSame(orders, lastLookup(ORDERS));
        assertSame(audit, lastLookup(AUDIT));

        assertMockEndpointsSatisfied();
    }

    @Test
    void placeholdersAreResolvedOnEveryExchange() throws Exception {
        getMockEndpoint("mock:left").expectedBodiesReceived("first", "third");
        getMockEndpoint("mock:right").expectedBodiesReceived("second");

        // the same recipient goes to another endpoint when the value of its placeholder changes
        Properties side = new Properties();
        context.getPropertiesComponent().setLocalProperties(side);
        try {
            side.setProperty("side", "left");
            template.sendBodyAndHeader("direct:recipientList", "first", "targets", "mock:{{side}}");
            NormalizedUri left = lastLookup("mock:left");
            side.setProperty("side", "right");
            template.sendBodyAndHeader("direct:recipientList", "second", "targets", "mock:{{side}}");
            side.setProperty("side", "left");
            template.sendBodyAndHeader("direct:recipientList", "third", "targets", "mock:{{side}}");
            // the cache is keyed on the resolved uri
            assertSame(left, lastLookup("mock:left"));
        } finally {
            context.getPropertiesComponent().setLocalProperties(null);
        }

        assertMockEndpointsSatisfied();
    }

    @Test
    void rejectedSchemesAreNotCached() throws Exception {
        getMockEndpoint(ORDERS).expectedBodiesReceived("first", "last");

        template.sendBodyAndHeader("direct:allowed", "first", "targets", ORDERS);
        NormalizedUri orders = lastLookup(ORDERS);
        // more rejected uris than the cache has entries: none of them takes the place of the accepted uri
        for (int i = 0; i < 20; i++) {
            String rejected = "seda:rejected" + i;
            assertThrows(CamelExecutionException.class,
                    () -> template.sendBodyAndHeader("direct:allowed", "rejected", "targets", rejected));
        }
        template.sendBodyAndHeader("direct:allowed", "last", "targets", ORDERS);
        assertSame(orders, lastLookup(ORDERS));

        assertMockEndpointsSatisfied();
    }

    @Test
    void unresolvedUrisAreNotCached() throws Exception {
        getMockEndpoint(ORDERS).expectedBodiesReceived("first", "unresolved", "last");

        template.sendBodyAndHeader("direct:ignoreInvalid", "first", "targets", ORDERS);
        NormalizedUri orders = lastLookup(ORDERS);
        // more invalid uris than the cache has entries, which the recipient list ignores
        StringBuilder invalid = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            invalid.append("unknown:invalid").append(i).append(',');
        }
        template.sendBodyAndHeader("direct:ignoreInvalid", "unresolved", "targets", invalid + ORDERS);
        template.sendBodyAndHeader("direct:ignoreInvalid", "last", "targets", ORDERS);
        assertSame(orders, lastLookup(ORDERS));

        assertMockEndpointsSatisfied();
    }

    @Test
    void cacheIsNotUsedWhenCachingIsDisabled() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(4);

        template.sendBodyAndHeader("direct:uncachedRecipientList", "first", "targets", ORDERS);
        NormalizedUri first = lastLookup(ORDERS);
        template.sendBodyAndHeader("direct:uncachedRecipientList", "second", "targets", ORDERS);
        assertNotSame(first, lastLookup(ORDERS));

        template.sendBodyAndHeader("direct:uncachedRoutingSlip", "third", "slip", ORDERS);
        NormalizedUri third = lastLookup(ORDERS);
        template.sendBodyAndHeader("direct:uncachedRoutingSlip", "fourth", "slip", ORDERS);
        assertNotSame(third, lastLookup(ORDERS));

        assertMockEndpointsSatisfied();
    }

    @Test
    void cacheIsClearedOnStop() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(4);

        template.sendBodyAndHeader("direct:recipientList", "first", "targets", ORDERS);
        NormalizedUri first = lastLookup(ORDERS);
        context.getRouteController().stopRoute("recipientList");
        context.getRouteController().startRoute("recipientList");
        template.sendBodyAndHeader("direct:recipientList", "second", "targets", ORDERS);
        assertNotSame(first, lastLookup(ORDERS));

        template.sendBodyAndHeader("direct:routingSlip", "third", "slip", ORDERS);
        NormalizedUri third = lastLookup(ORDERS);
        context.getRouteController().stopRoute("routingSlip");
        context.getRouteController().startRoute("routingSlip");
        template.sendBodyAndHeader("direct:routingSlip", "fourth", "slip", ORDERS);
        assertNotSame(third, lastLookup(ORDERS));

        assertMockEndpointsSatisfied();
    }

    private NormalizedUri lastLookup(String rawUri) {
        for (int i = lookups.size() - 1; i >= 0; i--) {
            NormalizedUri uri = lookups.get(i);
            if (rawUri.equals(uri.getRawUri())) {
                return uri;
            }
        }
        return fail("No lookup of " + rawUri);
    }

    private static ByteArrayInputStream streamOf(String body) {
        // stream caching turns the stream into a stream cache body
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Dynamic router bean: routes to the orders and then the audit endpoint.
     */
    public static final class StepRouter {
        public String route(Exchange exchange) {
            int step = exchange.getProperty("step", 0, Integer.class);
            exchange.setProperty("step", step + 1);
            return switch (step) {
                case 0 -> ORDERS;
                case 1 -> AUDIT;
                default -> null;
            };
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:recipientList").routeId("recipientList").recipientList(header("targets"));
                from("direct:parallel").recipientList(header("targets")).parallelProcessing();
                from("direct:routingSlip").routeId("routingSlip").routingSlip(header("slip"));
                from("direct:dynamicRouter").dynamicRouter(method("router", "route"));
                from("direct:allowed").recipientList(header("targets")).allowedSchemes("mock");
                from("direct:ignoreInvalid").recipientList(header("targets")).ignoreInvalidEndpoints();
                from("direct:uncachedRecipientList").recipientList(header("targets")).cacheSize(-1);
                from("direct:uncachedRoutingSlip").routingSlip(header("slip")).cacheSize(-1);
                from("seda:async").transform(body());
            }
        };
    }
}
