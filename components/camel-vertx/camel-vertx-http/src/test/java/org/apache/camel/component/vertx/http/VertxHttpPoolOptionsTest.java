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
import java.util.concurrent.atomic.AtomicInteger;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.PoolOptions;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class VertxHttpPoolOptionsTest {

    @Test
    public void testComponentPoolOptionsAreInherited() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            PoolOptions componentPoolOptions = new PoolOptions().setHttp1MaxSize(17);
            VertxHttpComponent component = new VertxHttpComponent();
            component.setPoolOptions(componentPoolOptions);
            context.addComponent("vertx-http", component);
            context.start();

            VertxHttpEndpoint endpoint = context.getEndpoint(
                    "vertx-http:http://localhost:8080/component-pool",
                    VertxHttpEndpoint.class);
            endpoint.start();

            assertEquals(17, endpoint.getConfiguration().getPoolOptions().getHttp1MaxSize());
        }
    }

    @Test
    public void testEndpointPoolOptionsOverrideComponentPoolOptions() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            PoolOptions componentPoolOptions = new PoolOptions().setHttp1MaxSize(17);
            PoolOptions endpointPoolOptions = new PoolOptions().setHttp1MaxSize(23);
            VertxHttpComponent component = new VertxHttpComponent();
            component.setPoolOptions(componentPoolOptions);
            context.addComponent("vertx-http", component);
            context.getRegistry().bind("endpointPoolOptions", endpointPoolOptions);
            context.start();

            VertxHttpEndpoint endpoint = context.getEndpoint(
                    "vertx-http:http://localhost:8080/endpoint-pool?poolOptions=#endpointPoolOptions",
                    VertxHttpEndpoint.class);
            endpoint.start();

            assertEquals(23, endpoint.getConfiguration().getPoolOptions().getHttp1MaxSize());
        }
    }

    @Test
    public void testConfiguredPoolAllowsMoreThanFiveConcurrentHttp1Requests() throws Exception {
        Vertx vertx = Vertx.vertx();
        AtomicInteger inFlight = new AtomicInteger();
        AtomicInteger maximumInFlight = new AtomicInteger();

        try {
            HttpServer server = vertx.createHttpServer();
            server.requestHandler(request -> {
                int current = inFlight.incrementAndGet();
                maximumInFlight.accumulateAndGet(current, Math::max);

                vertx.setTimer(300, timerId -> {
                    request.response().end("ok");
                    inFlight.decrementAndGet();
                });
            });

            int port = server.listen(0, "127.0.0.1")
                    .toCompletionStage()
                    .toCompletableFuture()
                    .get(10, TimeUnit.SECONDS)
                    .actualPort();

            try (DefaultCamelContext context = new DefaultCamelContext()) {
                VertxHttpComponent component = new VertxHttpComponent();
                component.setVertx(vertx);
                component.setPoolOptions(new PoolOptions().setHttp1MaxSize(20));
                context.addComponent("vertx-http", component);
                context.start();

                VertxHttpEndpoint endpoint = context.getEndpoint(
                        "vertx-http:http://127.0.0.1:" + port + "/pool-test",
                        VertxHttpEndpoint.class);
                endpoint.start();

                List<CompletableFuture<?>> requests = new ArrayList<>();
                for (int i = 0; i < 20; i++) {
                    requests.add(endpoint.getWebClient()
                            .get(port, "127.0.0.1", "/pool-test")
                            .send()
                            .toCompletionStage()
                            .toCompletableFuture());
                }

                CompletableFuture.allOf(requests.toArray(new CompletableFuture<?>[0]))
                        .get(15, TimeUnit.SECONDS);
            }

            assertTrue(maximumInFlight.get() > 5,
                    "Expected more than 5 concurrent HTTP/1.1 requests, but observed "
                                                  + maximumInFlight.get());
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }
}
