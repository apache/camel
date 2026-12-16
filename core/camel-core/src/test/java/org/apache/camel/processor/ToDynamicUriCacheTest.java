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

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Endpoint;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.bar.BarComponent;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.engine.DefaultEndpointRegistry;
import org.apache.camel.processor.ToDynamicSendDynamicAwareTest.BarEndpointUriFactory;
import org.apache.camel.spi.EndpointRegistry;
import org.apache.camel.spi.NormalizedEndpointUri;
import org.apache.camel.support.NormalizedUri;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToDynamicUriCacheTest extends ContextTestSupport {

    private final List<NormalizedUri> lookups = new CopyOnWriteArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = new DefaultCamelContext(createCamelRegistry()) {
            @Override
            protected EndpointRegistry createEndpointRegistry(Map<NormalizedEndpointUri, Endpoint> endpoints) {
                return new DefaultEndpointRegistry(getCamelContextReference(), endpoints) {
                    @Override
                    public Endpoint get(Object key) {
                        // Observe the actual key used by toD, even when the endpoint already exists.
                        if (key instanceof NormalizedUri uri && uri.isLiteralOptionBinding()) {
                            lookups.add(uri);
                        }
                        return super.get(key);
                    }
                };
            }
        };
        context.addComponent("bar", new BarComponent());
        context.getRegistry().bind("barFactory", new BarEndpointUriFactory());
        return context;
    }

    @Test
    void reusesOnlyTheLastMatchingUri() throws Exception {
        String orders = "mock:orders?retainLast=5&copyOnExchange=false";
        String reordered = "mock:orders?copyOnExchange=false&retainLast=5";
        getMockEndpoint(orders).expectedBodiesReceived("first", "second", "third", "fourth");
        getMockEndpoint("mock:other").expectedBodiesReceived("other");

        template.sendBodyAndHeader("direct:start", "first", "target", orders);
        template.sendBodyAndHeader("direct:start", "second", "target", " " + orders + " ");
        template.sendBodyAndHeader("direct:start", "third", "target", reordered);
        template.sendBodyAndHeader("direct:start", "other", "target", "mock:other");
        template.sendBodyAndHeader("direct:start", "fourth", "target", orders);

        assertMockEndpointsSatisfied();
        assertEquals(5, lookups.size());
        assertSame(lookups.get(0), lookups.get(1));
        // The same normalized endpoint can have different raw URIs for components that use them.
        assertEquals(lookups.get(0).getUri(), lookups.get(2).getUri());
        assertEquals(reordered, lookups.get(2).getRawUri());
        assertNotSame(lookups.get(0), lookups.get(4));
    }

    @Test
    void reusesTheStaticUriChosenByTheComponent() throws Exception {
        getMockEndpoint("mock:result").expectedBodiesReceived("Alice ordered tea", "Bob ordered coffee");

        template.sendBodyAndHeader("direct:order", "Alice", "drink", "tea");
        template.sendBodyAndHeader("direct:order", "Bob", "drink", "coffee");

        assertMockEndpointsSatisfied();
        assertEquals(2, lookups.size());
        assertEquals("bar:order", lookups.get(0).getRawUri());
        assertSame(lookups.get(0), lookups.get(1));
    }

    @Test
    void bypassesReuseWhenCachingIsDisabled() throws Exception {
        String target = "mock:orders";
        getMockEndpoint(target).expectedBodiesReceived("first", "second");

        template.sendBodyAndHeader("direct:uncached", "first", "target", target);
        template.sendBodyAndHeader("direct:uncached", "second", "target", target);

        assertMockEndpointsSatisfied();
        assertEquals(2, lookups.size());
        assertNotSame(lookups.get(0), lookups.get(1));
    }

    @Test
    void oversizedUriDoesNotReplaceTheCachedEntry() throws Exception {
        String atLimit = "mock:" + "x".repeat(4096 - "mock:".length());
        String oversized = atLimit + "x";
        getMockEndpoint(atLimit).expectedBodiesReceived("first", "last");
        getMockEndpoint(oversized).expectedBodiesReceived("second", "third");

        template.sendBodyAndHeader("direct:start", "first", "target", atLimit);
        template.sendBodyAndHeader("direct:start", "second", "target", oversized);
        template.sendBodyAndHeader("direct:start", "third", "target", oversized);
        template.sendBodyAndHeader("direct:start", "last", "target", atLimit);

        assertMockEndpointsSatisfied();
        assertEquals(4, lookups.size());
        assertNotSame(lookups.get(1), lookups.get(2));
        assertSame(lookups.get(0), lookups.get(3));
    }

    @Test
    void clearsLastUriOnStop() throws Exception {
        String target = "mock:orders";
        getMockEndpoint(target).expectedBodiesReceived("first", "second");

        template.sendBodyAndHeader("direct:start", "first", "target", target);
        context.getRouteController().stopRoute("orders");
        context.getRouteController().startRoute("orders");
        template.sendBodyAndHeader("direct:start", "second", "target", target);

        assertMockEndpointsSatisfied();
        assertEquals(2, lookups.size());
        assertNotSame(lookups.get(0), lookups.get(1));
    }

    @Test
    void rejectedSchemeDoesNotReplaceTheCachedEntry() throws Exception {
        String target = "mock:orders";
        getMockEndpoint(target).expectedBodiesReceived("first", "last");

        template.sendBodyAndHeader("direct:allowed", "first", "target", target);
        assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:allowed", "rejected", "target", "seda:other?size=5"));
        template.sendBodyAndHeader("direct:allowed", "last", "target", target);

        assertMockEndpointsSatisfied();
        // the rejected uri is not looked up
        assertEquals(2, lookups.size());
        assertSame(lookups.get(0), lookups.get(1));
    }

    @Test
    void unresolvedUriDoesNotReplaceTheCachedEntry() throws Exception {
        String target = "mock:orders";
        getMockEndpoint(target).expectedBodiesReceived("first", "last");

        template.sendBodyAndHeader("direct:start", "first", "target", target);
        assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:start", "unresolved", "target", "unknown:other"));
        template.sendBodyAndHeader("direct:start", "last", "target", target);

        assertMockEndpointsSatisfied();
        assertEquals(3, lookups.size());
        assertSame(lookups.get(0), lookups.get(2));
    }

    @Test
    void sendRunningDuringStopDoesNotKeepItsUri() throws Exception {
        BlockingTarget target = new BlockingTarget("mock:orders");
        getMockEndpoint("mock:orders");

        Future<Object> late = template.asyncSendBody("direct:slow", target);
        try {
            assertTrue(target.reached.await(20, TimeUnit.SECONDS));
            // the send waits in the expression, so the stop times out and stops the route anyway
            context.getRouteController().stopRoute("slow", 100, TimeUnit.MILLISECONDS);
        } finally {
            target.release.countDown();
            await().atMost(20, TimeUnit.SECONDS).until(late::isDone);
        }

        context.getRouteController().startRoute("slow");
        template.sendBody("direct:slow", target);

        assertEquals(2, lookups.size());
        assertNotSame(lookups.get(0), lookups.get(1));
    }

    public static final class BlockingTarget {
        private final String uri;
        private final CountDownLatch reached = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        BlockingTarget(String uri) {
            this.uri = uri;
        }

        public String getUri() throws InterruptedException {
            reached.countDown();
            if (!release.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("The test did not release the send");
            }
            return uri;
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("orders").toD("${header.target}");
                from("direct:order").toD("bar:order?drink=${header.drink}").to("mock:result");
                from("direct:uncached").toD("${header.target}", -1);
                from("direct:allowed").toD().allowedSchemes("mock").uri("${header.target}");
                from("direct:slow").routeId("slow").toD("${body.uri}");
            }
        };
    }
}
