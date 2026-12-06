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
package org.apache.camel.component.alibaba.oss;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.PollingConsumerPollStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The endpoint keeps the objects whose exchanges are still in flight. A start of the route after a stop creates a new
 * consumer. That consumer does not consume these objects while their exchanges are in flight. Removing another route
 * that consumes from the endpoint stops it. The stopped endpoint keeps these objects while its consumer runs.
 */
class OSSEndpointInProgressTest extends CamelTestSupport {

    private static final String URI
            = "alibaba-oss:bucket?ossClient=#ossClient&initialDelay=0&delay=10&pollStrategy=#countPolls";

    private final Map<String, AtomicInteger> gets = new ConcurrentHashMap<>();
    private final Map<Consumer, AtomicInteger> polls = new ConcurrentHashMap<>();
    private final CountDownLatch inRoute = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("ossClient", ossClient());
        // counts the completed polls of each consumer
        context.getRegistry().bind("countPolls", new PollingConsumerPollStrategy() {
            @Override
            public boolean begin(Consumer consumer, Endpoint endpoint) {
                return true;
            }

            @Override
            public void commit(Consumer consumer, Endpoint endpoint, int polledMessages) {
                polls.computeIfAbsent(consumer, c -> new AtomicInteger()).incrementAndGet();
            }

            @Override
            public boolean rollback(Consumer consumer, Endpoint endpoint, int retryCounter, Exception e) {
                return false;
            }
        });
        return context;
    }

    @AfterEach
    void releaseRoute() {
        release.countDown();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from(URI)
                        .routeId("oss")
                        .convertBodyTo(String.class)
                        .to("seda:hold");

                // seda hands the on completions of the exchange over to this route
                from("seda:hold")
                        .process(e -> {
                            inRoute.countDown();
                            release.await(20, TimeUnit.SECONDS);
                        });
            }
        };
    }

    @Test
    void newConsumerDoesNotConsumeAnObjectInFlight() throws Exception {
        assertThat(inRoute.await(20, TimeUnit.SECONDS)).as("the object was not consumed").isTrue();
        Consumer first = context.getRoute("oss").getConsumer();

        // the exchange of a.txt is still held in the seda route
        context.getRouteController().stopRoute("oss");
        context.getRouteController().startRoute("oss");
        Consumer second = context.getRoute("oss").getConsumer();
        assertThat(second).as("the start of the route creates a new consumer").isNotSameAs(first);
        await().atMost(20, TimeUnit.SECONDS).until(() -> polls(second) >= 2);

        assertThat(gets("a.txt"))
                .as("the new consumer consumed a.txt again while its first exchange was still in flight")
                .isEqualTo(1);
    }

    @Test
    void removingAnotherRouteKeepsAnObjectInFlight() throws Exception {
        removeSecondRoute();

        assertThat(gets("a.txt"))
                .as("the consumer consumed a.txt again after the removal of the second route")
                .isEqualTo(1);
    }

    /**
     * Waits until the seda route holds the exchange of a.txt. Then adds a second route that consumes from the endpoint
     * of the route "oss", and stops and removes it. Then waits for two more polls of the consumer of the route "oss".
     */
    private void removeSecondRoute() throws Exception {
        assertThat(inRoute.await(20, TimeUnit.SECONDS))
                .as("the exchange of a.txt did not reach the seda route")
                .isTrue();
        OSSConsumer first = (OSSConsumer) context.getRoute("oss").getConsumer();
        OSSEndpoint endpoint = (OSSEndpoint) first.getEndpoint();

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // Camel refuses to start a second consumer of this endpoint while the route "oss" runs
                from(URI).routeId("second").autoStartup(false).to("seda:hold");
            }
        });
        context.getRouteController().stopRoute("second");
        context.removeRoute("second");
        assertThat(endpoint.isStoppingOrStopped())
                .as("the removal of the second route did not stop the endpoint")
                .isTrue();

        int polled = polls(first);
        await().atMost(20, TimeUnit.SECONDS).until(() -> polls(first) >= polled + 2);
    }

    private int polls(Consumer consumer) {
        AtomicInteger n = polls.get(consumer);
        return n != null ? n.get() : 0;
    }

    private int gets(String key) {
        AtomicInteger n = gets.get(key);
        return n != null ? n.get() : 0;
    }

    private OSSClient ossClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenAnswer(i -> {
            ObjectSummary summary = Mockito.mock(ObjectSummary.class);
            Mockito.when(summary.key()).thenReturn("a.txt");
            ListObjectsV2Result result = Mockito.mock(ListObjectsV2Result.class);
            Mockito.when(result.contents()).thenReturn(List.of(summary));
            return result;
        });
        Mockito.when(client.getObject(Mockito.any(GetObjectRequest.class))).thenAnswer(i -> {
            String key = i.<GetObjectRequest> getArgument(0).key();
            gets.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
            GetObjectResult result = Mockito.mock(GetObjectResult.class);
            Mockito.when(result.body()).thenReturn(new ByteArrayInputStream(key.getBytes(StandardCharsets.UTF_8)));
            return result;
        });
        return client;
    }
}
