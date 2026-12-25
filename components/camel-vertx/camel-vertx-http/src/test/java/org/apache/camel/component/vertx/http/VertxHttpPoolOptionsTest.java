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
package org.apache.camel.component.vertx.http;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.client.WebClientOptions;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class VertxHttpPoolOptionsTest {

    @Test
    public void testDefaultPoolOptions() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addComponent("vertx-http", new VertxHttpComponent());
            context.start();

            VertxHttpEndpoint endpoint = context.getEndpoint(
                    "vertx-http:http://localhost:8080/default-pool",
                    VertxHttpEndpoint.class);
            endpoint.start();

            VertxHttpConfiguration configuration = endpoint.getConfiguration();
            assertEquals(5, configuration.getMaxPoolSize());
            assertEquals(-1, configuration.getMaxWaitQueueSize());
            assertEquals(0L, configuration.getMaxPoolLifetime());
        }
    }

    @Test
    public void testEndpointPoolOptions() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addComponent("vertx-http", new VertxHttpComponent());
            context.start();

            VertxHttpEndpoint endpoint = context.getEndpoint(
                    "vertx-http:http://localhost:8080/custom-pool"
                                                             + "?maxPoolSize=17&maxWaitQueueSize=23&maxPoolLifetime=2592000000",
                    VertxHttpEndpoint.class);
            endpoint.start();

            VertxHttpConfiguration configuration = endpoint.getConfiguration();
            assertEquals(17, configuration.getMaxPoolSize());
            assertEquals(23, configuration.getMaxWaitQueueSize());
            assertEquals(2_592_000_000L, configuration.getMaxPoolLifetime());
        }
    }

    @Test
    public void testConfiguredPoolAllowsMoreThanFiveConcurrentHttp1Requests() throws Exception {
        Vertx vertx = Vertx.vertx();
        AtomicInteger inFlight = new AtomicInteger();
        AtomicInteger maximumInFlight = new AtomicInteger();
        AtomicBoolean responsesReleased = new AtomicBoolean();
        AtomicLong fallbackTimerId = new AtomicLong();
        List<HttpServerRequest> pendingRequests = new ArrayList<>();

        try {
            HttpServer server = vertx.createHttpServer();
            server.requestHandler(request -> {
                int current = inFlight.incrementAndGet();
                maximumInFlight.accumulateAndGet(current, Math::max);

                synchronized (pendingRequests) {
                    if (responsesReleased.get()) {
                        request.response().end("ok");
                        inFlight.decrementAndGet();
                    } else {
                        pendingRequests.add(request);
                        if (inFlight.get() >= 6) {
                            vertx.cancelTimer(fallbackTimerId.get());
                            releasePendingRequests(pendingRequests, responsesReleased, inFlight);
                        }
                    }
                }
            });

            int port = server.listen(0, "127.0.0.1")
                    .toCompletionStage()
                    .toCompletableFuture()
                    .get(10, TimeUnit.SECONDS)
                    .actualPort();

            // Release the held responses after 10 seconds as a fallback, so the test cannot hang
            // if the configured pool limit is still five connections.
            fallbackTimerId.set(vertx.setTimer(10_000,
                    timerId -> releasePendingRequests(pendingRequests, responsesReleased, inFlight)));

            try (DefaultCamelContext context = new DefaultCamelContext()) {
                VertxHttpComponent component = new VertxHttpComponent();
                component.setVertx(vertx);
                // PoolOptions are separate from WebClientOptions in Vert.x 5 and must
                // still be applied when a custom WebClientOptions instance is supplied.
                component.setWebClientOptions(new WebClientOptions());
                context.addComponent("vertx-http", component);
                context.start();

                ProducerTemplate template = context.createProducerTemplate();
                try {
                    template.start();
                    String endpointUri = "vertx-http:http://127.0.0.1:" + port
                                         + "/pool-test?maxPoolSize=20";
                    List<CompletableFuture<Object>> requests = new ArrayList<>();
                    for (int i = 0; i < 20; i++) {
                        requests.add(template.asyncRequestBody(endpointUri, null));
                    }
                    CompletableFuture.allOf(requests.toArray(new CompletableFuture<?>[0]))
                            .get(20, TimeUnit.SECONDS);
                } finally {
                    template.stop();
                }
            }

            assertTrue(maximumInFlight.get() > 5,
                    "Expected more than 5 concurrent HTTP/1.1 requests, but observed "
                                                  + maximumInFlight.get());
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    private static void releasePendingRequests(
            List<HttpServerRequest> pendingRequests,
            AtomicBoolean responsesReleased,
            AtomicInteger inFlight) {
        synchronized (pendingRequests) {
            if (responsesReleased.compareAndSet(false, true)) {
                for (HttpServerRequest pendingRequest : pendingRequests) {
                    pendingRequest.response().end("ok");
                    inFlight.decrementAndGet();
                }
                pendingRequests.clear();
            }
        }
    }
}
