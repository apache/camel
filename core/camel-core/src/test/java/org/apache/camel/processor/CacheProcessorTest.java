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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.log.ConsumingAppender;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.support.MemoryKeyValueRepository;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Tests for the Cache EIP processor.
 */
class CacheProcessorTest extends ContextTestSupport {

    @Test
    void testCacheHitSkipsBlock() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        MockEndpoint service = getMockEndpoint("mock:service");

        // First call — cache miss, service is called
        mock.expectedMessageCount(1);
        service.expectedMessageCount(1);
        template.sendBodyAndHeader("direct:cached", "request1", "productId", "A");
        MockEndpoint.assertIsSatisfied(context);
        assertThat(mock.getReceivedExchanges().get(0).getMessage().getBody(String.class))
                .isEqualTo("response-A");

        // Second call — cache hit, service is NOT called again
        mock.reset();
        service.reset();
        mock.expectedMessageCount(1);
        service.expectedMessageCount(0);
        template.sendBodyAndHeader("direct:cached", "request2", "productId", "A");
        MockEndpoint.assertIsSatisfied(context);
        assertThat(mock.getReceivedExchanges().get(0).getMessage().getBody(String.class))
                .isEqualTo("response-A");
    }

    @Test
    void testCacheMissExecutesBlock() throws Exception {
        MockEndpoint service = getMockEndpoint("mock:service");

        // Different keys — both are cache misses
        service.expectedMessageCount(2);
        template.sendBodyAndHeader("direct:cached", "req1", "productId", "A");
        template.sendBodyAndHeader("direct:cached", "req2", "productId", "B");
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testCacheWithTtlExpiry() throws Exception {
        MockEndpoint service = getMockEndpoint("mock:ttl-service");

        // First call — cache miss
        service.expectedMessageCount(1);
        template.sendBodyAndHeader("direct:cached-ttl", "req1", "productId", "A");
        MockEndpoint.assertIsSatisfied(context);

        // Wait for TTL to expire (200ms TTL)
        await().atMost(2, TimeUnit.SECONDS).pollDelay(300, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> {
                    // After expiry — cache miss again, service called again
                    service.reset();
                    service.expectedMessageCount(1);
                    template.sendBodyAndHeader("direct:cached-ttl", "req2", "productId", "A");
                    MockEndpoint.assertIsSatisfied(context);
                });
    }

    @Test
    void testCacheNullKeyBypassesCache() throws Exception {
        MockEndpoint service = getMockEndpoint("mock:service");

        // Null key — always executes block (no caching)
        service.expectedMessageCount(2);
        template.sendBody("direct:cached", "req1"); // no productId header → null key
        template.sendBody("direct:cached", "req2"); // still no key → executes again
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testCacheDoesNotCacheFailedExchange() throws Exception {
        MockEndpoint service = getMockEndpoint("mock:failing-service");

        // First call — service throws exception, result NOT cached
        service.expectedMessageCount(1);
        try {
            template.sendBodyAndHeader("direct:cached-failing", "req1", "productId", "A");
        } catch (Exception e) {
            // expected
        }
        MockEndpoint.assertIsSatisfied(context);

        // Second call — cache miss (because failure was not cached), service called again
        service.reset();
        service.expectedMessageCount(1);
        try {
            template.sendBodyAndHeader("direct:cached-failing", "req2", "productId", "A");
        } catch (Exception e) {
            // expected
        }
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testCacheNullBodyNotCachedByDefault() throws Exception {
        MockEndpoint service = getMockEndpoint("mock:null-service");

        // First call — null body result, not cached (cacheNull=false by default)
        service.expectedMessageCount(1);
        template.sendBodyAndHeader("direct:cached-null", "req1", "productId", "A");
        MockEndpoint.assertIsSatisfied(context);

        // Second call — cache miss (null was not cached), service called again
        service.reset();
        service.expectedMessageCount(1);
        template.sendBodyAndHeader("direct:cached-null", "req2", "productId", "A");
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testCacheNullBodyCachedWhenCacheNullTrue() throws Exception {
        MockEndpoint service = getMockEndpoint("mock:cache-null-service");

        // First call — null body result IS cached when cacheNull(true)
        service.expectedMessageCount(1);
        template.sendBodyAndHeader("direct:cached-null-true", "req1", "productId", "A");
        MockEndpoint.assertIsSatisfied(context);

        // Second call — cache hit (null WAS cached), service is NOT called again
        service.reset();
        service.expectedMessageCount(0);
        template.sendBodyAndHeader("direct:cached-null-true", "req2", "productId", "A");
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testCacheExpressionClauseForm() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:clause-result");
        MockEndpoint service = getMockEndpoint("mock:clause-service");

        // First call — cache miss
        service.expectedMessageCount(1);
        mock.expectedMessageCount(1);
        template.sendBodyAndHeader("direct:cached-clause", "req1", "productId", "X");
        MockEndpoint.assertIsSatisfied(context);

        // Second call — cache hit
        service.reset();
        mock.reset();
        service.expectedMessageCount(0);
        mock.expectedMessageCount(1);
        template.sendBodyAndHeader("direct:cached-clause", "req2", "productId", "X");
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testStreamBodyIsCachedAsBytes() throws Exception {
        KeyValueRepository repo = new MemoryKeyValueRepository();
        byte[] json = "{\"id\":\"C-1\",\"name\":\"Acme\"}".getBytes(StandardCharsets.UTF_8);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // the body after an HTTP call: a stream cache, which cannot be stored as it is
                from("direct:stream")
                        .cache(simple("${header.customerId}")).keyValueRepository(repo)
                            .to("mock:stream-service")
                            .process(e -> e.getMessage().setBody(new InputStreamCache(json)))
                        .end()
                        .to("mock:stream-result");
            }
        });
        MockEndpoint service = getMockEndpoint("mock:stream-service");
        MockEndpoint result = getMockEndpoint("mock:stream-result");
        service.expectedMessageCount(1);
        result.expectedMessageCount(3);

        for (int i = 0; i < 3; i++) {
            template.sendBodyAndHeader("direct:stream", "order-" + i, "customerId", "C-1");
        }

        // the slow service is called once, and every message gets the whole body
        MockEndpoint.assertIsSatisfied(context);
        assertThat(repo.get("C-1")).isInstanceOf(byte[].class).isEqualTo(json);
        for (Exchange exchange : result.getReceivedExchanges()) {
            assertThat(exchange.getMessage().getBody(byte[].class)).isEqualTo(json);
        }
    }

    @Test
    void testBodyOfAnotherTypeIsNotCached() throws Exception {
        KeyValueRepository repo = new MemoryKeyValueRepository();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:map")
                        .cache(simple("${header.customerId}")).keyValueRepository(repo)
                            .to("mock:map-service")
                            .process(e -> e.getMessage().setBody(Map.of("id", "C-1")))
                        .end()
                        .to("mock:map-result");
            }
        });
        MockEndpoint service = getMockEndpoint("mock:map-service");
        MockEndpoint result = getMockEndpoint("mock:map-result");
        service.expectedMessageCount(2);
        result.expectedMessageCount(2);

        template.sendBodyAndHeader("direct:map", "order-1", "customerId", "C-1");
        template.sendBodyAndHeader("direct:map", "order-2", "customerId", "C-1");

        // a cache that cannot store the body does not fail the exchange: the block runs every time
        MockEndpoint.assertIsSatisfied(context);
        assertThat(repo.contains("C-1")).isFalse();
        assertThat(result.getReceivedExchanges().get(1).getMessage().getBody()).isEqualTo(Map.of("id", "C-1"));
    }

    @Test
    void testBodyOfAnotherTypeWarnsOnlyOnce() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:warn")
                        .cache(simple("${header.customerId}"))
                            .process(e -> e.getMessage().setBody(Map.of("id", "C-1")))
                        .end();
            }
        });
        String logger = CacheProcessor.class.getName();
        Queue<Level> levels = new ConcurrentLinkedQueue<>();
        ConsumingAppender.newAppender(logger, "CacheProcessorTest", Level.DEBUG, event -> {
            if (event.getMessage().getFormattedMessage().startsWith("Cache write skipped")) {
                levels.add(event.getLevel());
            }
        });
        try {
            template.sendBodyAndHeader("direct:warn", "order-1", "customerId", "C-1");
            template.sendBodyAndHeader("direct:warn", "order-2", "customerId", "C-2");
        } finally {
            LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
            ctx.getConfiguration().removeLogger(logger);
            ctx.updateLoggers();
        }

        // a route that always has such a body must not flood the log with one WARN per message
        assertThat(levels).containsExactly(Level.WARN, Level.DEBUG);
    }

    @Test
    void testStreamThatCannotBeReadFailsTheExchange() throws Exception {
        KeyValueRepository repo = new MemoryKeyValueRepository();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // without stream caching, the cache is the first to read the stream
                from("direct:broken-stream").streamCache("false")
                        .cache(simple("${header.customerId}")).keyValueRepository(repo)
                        .process(e -> e.getMessage().setBody(new InputStream() {
                            @Override
                            public int read() throws IOException {
                                throw new IOException("connection reset");
                            }
                        }))
                        .end()
                        .to("mock:broken-result");
            }
        });
        getMockEndpoint("mock:broken-result").expectedMessageCount(0);

        Exchange out = template.send("direct:broken-stream", e -> e.getMessage().setHeader("customerId", "C-1"));

        // not a cache error: the route fails, as it would without the cache, and does not go on with a broken body
        MockEndpoint.assertIsSatisfied(context);
        assertThat(out.getException()).isNotNull();
        assertThat(repo.contains("C-1")).isFalse();
    }

    @Test
    void testDocumentedInvalidationRecipeDropsCachedEntry() throws Exception {
        KeyValueRepository repo = new MemoryKeyValueRepository();
        context.getRegistry().bind("productCache", repo);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:getProduct")
                        .cache(simple("${header.productId}")).keyValueRepository("productCache")
                        .process(e -> e.getMessage().setBody("v" + e.getIn().getHeader("version", Integer.class)))
                        .end();

                from("direct:invalidate")
                        .process(exchange -> {
                            String productId = exchange.getIn().getHeader("productId", String.class);
                            KeyValueRepository cache = exchange.getContext().getRegistry()
                                    .lookupByNameAndType("productCache", KeyValueRepository.class);
                            cache.delete(productId);
                        });
            }
        });

        assertThat(template.requestBodyAndHeaders("direct:getProduct", null,
                Map.of("productId", "42", "version", 1))).isEqualTo("v1");
        // cached — version 2 ignored
        assertThat(template.requestBodyAndHeaders("direct:getProduct", null,
                Map.of("productId", "42", "version", 2))).isEqualTo("v1");

        // invalidate via recipe from docs
        template.sendBodyAndHeader("direct:invalidate", null, "productId", "42");

        // cache miss — reloads with version 2
        assertThat(template.requestBodyAndHeaders("direct:getProduct", null,
                Map.of("productId", "42", "version", 2))).isEqualTo("v2");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // Basic cache route
                from("direct:cached")
                        .cache(simple("${header.productId}"))
                            .to("mock:service")
                            .setBody(simple("response-${header.productId}"))
                        .end()
                        .to("mock:result");

                // Cache with short TTL
                from("direct:cached-ttl")
                        .cache(simple("${header.productId}"))
                            .ttl(200)
                            .to("mock:ttl-service")
                            .setBody(simple("response-${header.productId}"))
                        .end()
                        .to("mock:ttl-result");

                // Cache with a failing service
                from("direct:cached-failing")
                        .cache(simple("${header.productId}"))
                            .to("mock:failing-service")
                            .throwException(new IllegalStateException("service error"))
                        .end()
                        .to("mock:failing-result");

                // Cache with null body
                from("direct:cached-null")
                        .cache(simple("${header.productId}"))
                            .to("mock:null-service")
                            .setBody(constant(null))
                        .end()
                        .to("mock:null-result");

                // Cache with null body and cacheNull=true
                from("direct:cached-null-true")
                        .cache(simple("${header.productId}")).cacheNull(true)
                            .to("mock:cache-null-service")
                            .setBody(constant(null))
                        .end()
                        .to("mock:cache-null-result");

                // Expression clause form
                from("direct:cached-clause")
                        .cache().simple("${header.productId}")
                            .to("mock:clause-service")
                            .setBody(simple("clause-response-${header.productId}"))
                        .end()
                        .to("mock:clause-result");
            }
        };
    }
}
