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
import org.apache.camel.component.properties.DefaultPropertiesParser;
import org.apache.camel.component.properties.PropertiesComponent;
import org.apache.camel.component.properties.PropertiesLookup;
import org.apache.camel.component.properties.PropertiesParser;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.engine.DefaultEndpointRegistry;
import org.apache.camel.processor.async.MyAsyncComponent;
import org.apache.camel.spi.EndpointRegistry;
import org.apache.camel.spi.NormalizedEndpointUri;
import org.apache.camel.support.NormalizedUri;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    private record Lookup(NormalizedUri uri, Thread thread) {
    }

    // the lookups of the current send
    private final List<Lookup> lookups = new CopyOnWriteArrayList<>();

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
                            lookups.add(new Lookup(uri, Thread.currentThread()));
                        }
                        return super.get(key);
                    }
                };
            }
        };
        context.addComponent("async", new MyAsyncComponent());
        context.getRegistry().bind("router", new StepRouter());
        return context;
    }

    @Test
    void recipientListReusesTheUrisOfSeveralRecipients() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(3);
        getMockEndpoint(AUDIT).expectedMessageCount(3);

        send("direct:recipientList", "first", ORDERS + "," + AUDIT);
        NormalizedUri orders = lookupOf(ORDERS);
        NormalizedUri audit = lookupOf(AUDIT);
        send("direct:recipientList", "second", ORDERS + "," + AUDIT);
        assertSame(orders, lookupOf(ORDERS));
        assertSame(audit, lookupOf(AUDIT));
        // the recipients are trimmed before the lookup
        send("direct:recipientList", "third", " " + AUDIT + " , " + ORDERS + " ");
        assertSame(orders, lookupOf(ORDERS));
        assertSame(audit, lookupOf(AUDIT));

        assertMockEndpointsSatisfied();
    }

    @Test
    void recipientListReusesTheUrisOfParallelRecipientsWithStreamCache() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(2);
        getMockEndpoint(AUDIT).expectedMessageCount(2);

        // the recipients are read before any is sent, as the stream cache body is copied for each of them
        send("direct:parallel", streamOf("first"), ORDERS + "," + AUDIT);
        NormalizedUri orders = lookupOf(ORDERS);
        NormalizedUri audit = lookupOf(AUDIT);
        send("direct:parallel", streamOf("second"), ORDERS + "," + AUDIT);
        assertSame(orders, lookupOf(ORDERS));
        assertSame(audit, lookupOf(AUDIT));

        assertMockEndpointsSatisfied();
    }

    @Test
    void routingSlipReusesTheUrisOfItsSteps() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(2);
        getMockEndpoint(AUDIT).expectedMessageCount(2);

        send("direct:routingSlip", "first", ORDERS + "," + AUDIT);
        NormalizedUri orders = lookupOf(ORDERS);
        NormalizedUri audit = lookupOf(AUDIT);
        send("direct:routingSlip", "second", ORDERS + "," + AUDIT);
        assertSame(orders, lookupOf(ORDERS));
        assertSame(audit, lookupOf(AUDIT));

        assertMockEndpointsSatisfied();
    }

    @Test
    void routingSlipReusesTheUrisOfStepsAfterAnAsynchronousStep() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(2);
        getMockEndpoint(AUDIT).expectedMessageCount(2);

        // the async step completes on a thread of its producer, which then continues with the remaining steps
        String slip = "async:bye:camel?delay=0," + ORDERS + "," + AUDIT;
        send("direct:routingSlip", "first", slip);
        NormalizedUri orders = lookupOf(ORDERS);
        NormalizedUri audit = lookupOf(AUDIT);
        send("direct:routingSlip", "second", slip);
        assertSame(orders, lookupOf(ORDERS));
        assertSame(audit, lookupOf(AUDIT));
        assertNotSame(Thread.currentThread(), threadOf(ORDERS));
        assertNotSame(Thread.currentThread(), threadOf(AUDIT));

        assertMockEndpointsSatisfied();
    }

    @Test
    void dynamicRouterReusesTheUrisOfItsSteps() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(2);
        getMockEndpoint(AUDIT).expectedMessageCount(2);

        send("direct:dynamicRouter", "first", null);
        NormalizedUri orders = lookupOf(ORDERS);
        NormalizedUri audit = lookupOf(AUDIT);
        send("direct:dynamicRouter", "second", null);
        assertSame(orders, lookupOf(ORDERS));
        assertSame(audit, lookupOf(AUDIT));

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
            send("direct:recipientList", "first", "mock:{{side}}");
            NormalizedUri left = lookupOf("mock:left");
            side.setProperty("side", "right");
            send("direct:recipientList", "second", "mock:{{side}}");
            lookupOf("mock:right");
            side.setProperty("side", "left");
            send("direct:recipientList", "third", "mock:{{side}}");
            // the cache is keyed on the resolved uri
            assertSame(left, lookupOf("mock:left"));
        } finally {
            context.getPropertiesComponent().setLocalProperties(null);
        }

        assertMockEndpointsSatisfied();
    }

    @Test
    void placeholderResolvedToNullFailsAsWithoutCache() {
        // a custom properties parser can resolve a uri to null
        PropertiesComponent pc = (PropertiesComponent) context.getPropertiesComponent();
        PropertiesParser parser = pc.getPropertiesParser();
        pc.setPropertiesParser(new DefaultPropertiesParser(pc) {
            @Override
            public String parseUri(
                    String text, PropertiesLookup properties, boolean defaultFallbackEnabled, boolean keepUnresolvedOptional,
                    boolean nestedPlaceholder) {
                return "{{empty}}".equals(text)
                        ? null
                        : super.parseUri(text, properties, defaultFallbackEnabled, keepUnresolvedOptional, nestedPlaceholder);
            }
        });
        try {
            Exception cached = assertThrows(CamelExecutionException.class,
                    () -> send("direct:recipientList", "cached", "{{empty}}"));
            Exception uncached = assertThrows(CamelExecutionException.class,
                    () -> send("direct:uncachedRecipientList", "uncached", "{{empty}}"));
            assertEquals(uncached.getCause().getClass(), cached.getCause().getClass());
            assertEquals(uncached.getCause().getMessage(), cached.getCause().getMessage());
        } finally {
            pc.setPropertiesParser(parser);
        }
    }

    @Test
    void rejectedSchemesAreNotCached() throws Exception {
        getMockEndpoint(ORDERS).expectedBodiesReceived("first", "last");

        send("direct:allowed", "first", ORDERS);
        NormalizedUri orders = lookupOf(ORDERS);
        // more rejected uris than the cache has entries: none of them takes the place of the accepted uri
        for (int i = 0; i < 20; i++) {
            String rejected = "seda:rejected" + i;
            assertThrows(CamelExecutionException.class, () -> send("direct:allowed", "rejected", rejected));
        }
        send("direct:allowed", "last", ORDERS);
        assertSame(orders, lookupOf(ORDERS));

        assertMockEndpointsSatisfied();
    }

    @Test
    void unresolvedUrisAreNotCached() throws Exception {
        getMockEndpoint(ORDERS).expectedBodiesReceived("first", "unresolved", "last");

        send("direct:ignoreInvalid", "first", ORDERS);
        NormalizedUri orders = lookupOf(ORDERS);
        // more invalid uris than the cache has entries, which the recipient list ignores
        StringBuilder invalid = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            invalid.append("unknown:invalid").append(i).append(',');
        }
        send("direct:ignoreInvalid", "unresolved", invalid + ORDERS);
        send("direct:ignoreInvalid", "last", ORDERS);
        assertSame(orders, lookupOf(ORDERS));

        assertMockEndpointsSatisfied();
    }

    @Test
    void cacheIsNotUsedWhenCachingIsDisabled() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(4);

        send("direct:uncachedRecipientList", "first", ORDERS);
        NormalizedUri first = lookupOf(ORDERS);
        send("direct:uncachedRecipientList", "second", ORDERS);
        assertNotSame(first, lookupOf(ORDERS));

        send("direct:uncachedRoutingSlip", "third", ORDERS);
        NormalizedUri third = lookupOf(ORDERS);
        send("direct:uncachedRoutingSlip", "fourth", ORDERS);
        assertNotSame(third, lookupOf(ORDERS));

        assertMockEndpointsSatisfied();
    }

    @Test
    void cacheIsClearedOnRestart() throws Exception {
        getMockEndpoint(ORDERS).expectedMessageCount(4);

        send("direct:recipientList", "first", ORDERS);
        NormalizedUri first = lookupOf(ORDERS);
        context.getRouteController().stopRoute("recipientList");
        context.getRouteController().startRoute("recipientList");
        send("direct:recipientList", "second", ORDERS);
        assertNotSame(first, lookupOf(ORDERS));

        send("direct:routingSlip", "third", ORDERS);
        NormalizedUri third = lookupOf(ORDERS);
        context.getRouteController().stopRoute("routingSlip");
        context.getRouteController().startRoute("routingSlip");
        send("direct:routingSlip", "fourth", ORDERS);
        assertNotSame(third, lookupOf(ORDERS));

        assertMockEndpointsSatisfied();
    }

    /**
     * Sends a message with the given recipients, observing only the lookups of this send.
     */
    private void send(String uri, Object body, String recipients) {
        lookups.clear();
        template.requestBodyAndHeader(uri, body, "recipients", recipients);
    }

    private NormalizedUri lookupOf(String rawUri) {
        return lastLookup(rawUri).uri();
    }

    private Thread threadOf(String rawUri) {
        return lastLookup(rawUri).thread();
    }

    private Lookup lastLookup(String rawUri) {
        for (int i = lookups.size() - 1; i >= 0; i--) {
            Lookup lookup = lookups.get(i);
            if (rawUri.equals(lookup.uri().getRawUri())) {
                return lookup;
            }
        }
        return fail("No lookup of " + rawUri + " in the last send");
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
                from("direct:recipientList").routeId("recipientList").recipientList(header("recipients"));
                from("direct:parallel").recipientList(header("recipients")).parallelProcessing();
                from("direct:routingSlip").routeId("routingSlip").routingSlip(header("recipients"));
                from("direct:dynamicRouter").dynamicRouter(method("router", "route"));
                from("direct:allowed").recipientList(header("recipients")).allowedSchemes("mock");
                from("direct:ignoreInvalid").recipientList(header("recipients")).ignoreInvalidEndpoints();
                from("direct:uncachedRecipientList").recipientList(header("recipients")).cacheSize(-1);
                from("direct:uncachedRoutingSlip").routingSlip(header("recipients")).cacheSize(-1);
            }
        };
    }
}
