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
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.DeleteObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * When a get fails with an Error, such as an OutOfMemoryError, the poll releases the objects it did not consume. These
 * include the object of that get and the objects behind it. A later poll, or the consumer of a restarted route, can
 * take them again. An object whose exchange is still in flight stays in progress until its exchange is done. With
 * includeBody=false, the consumer aborts and then closes the stream when an Error fails the creation of the exchange.
 * The fake bucket holds its keys in a list and lists them in one page, in that order. A delete removes a key. The get
 * of an object throws the Error that a test sets for it, once. A test can also set the result of a get.
 */
class OSSConsumerErrorInPollTest extends CamelTestSupport {

    // the keys of the objects of the fake bucket, in the order of the listing
    private final List<String> keys = new CopyOnWriteArrayList<>();
    // the Error that the next get of an object throws, by key
    private final Map<String, Error> errors = new ConcurrentHashMap<>();
    // the number of gets of each object
    private final Map<String, AtomicInteger> gets = new ConcurrentHashMap<>();
    // the result that the get of an object returns, by key, instead of a result whose content is the key
    private final Map<String, GetObjectResult> results = new ConcurrentHashMap<>();
    private final CountDownLatch inRoute = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("ossClient", ossClient());
        return context;
    }

    @AfterEach
    void releaseRoute() {
        release.countDown();
    }

    @Test
    void objectsOfAPollThatFailedWithAnErrorAreConsumedByTheNextPoll() throws Exception {
        keys.addAll(List.of("a.txt", "b.txt", "c.txt", "d.txt"));
        // an Error that is no VirtualMachineError: the scheduler of a route polls again after it
        NoClassDefFoundError error = new NoClassDefFoundError("made/up/Name");
        errors.put("b.txt", error);
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a.txt", "b.txt", "c.txt", "d.txt");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&startScheduler=false&deleteAfterRead=true").routeId("oss")
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        assertThatThrownBy(() -> ossConsumer().poll()).isSameAs(error);
        assertThat(keys).as("the objects left after the first poll").containsExactly("b.txt", "c.txt", "d.txt");

        assertThat(ossConsumer().poll()).as("the objects that the second poll consumed").isEqualTo(3);
        assertThat(keys).as("the objects left after the second poll").isEmpty();
        mock.assertIsSatisfied();
    }

    @Test
    void objectsOfAPollThatFailedWithAnOutOfMemoryErrorAreConsumedAfterARestart() throws Exception {
        keys.addAll(List.of("a.txt", "b.txt", "c.txt", "d.txt"));
        OutOfMemoryError error = new OutOfMemoryError("made up");
        errors.put("b.txt", error);
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a.txt");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&initialDelay=0&delay=10&deleteAfterRead=true").routeId("oss")
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        // Camel stops the consumer after a VirtualMachineError of a poll, until a restart of the route
        OSSConsumer consumer = ossConsumer();
        await().atMost(20, TimeUnit.SECONDS).until(() -> consumer.getFatalError() != null);
        assertThat(consumer.getFatalError()).isSameAs(error);
        mock.assertIsSatisfied();

        mock.reset();
        mock.expectedBodiesReceived("b.txt", "c.txt", "d.txt");
        context.getRouteController().stopRoute("oss");
        context.getRouteController().startRoute("oss");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(
                () -> assertThat(keys).as("the objects left after the restart of the route").isEmpty());
        mock.assertIsSatisfied();
    }

    @Test
    void objectInFlightIsNotConsumedAgainAfterAnError() throws Exception {
        keys.addAll(List.of("a.txt", "b.txt", "c.txt", "d.txt"));
        NoClassDefFoundError error = new NoClassDefFoundError("made/up/Name");
        errors.put("b.txt", error);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&startScheduler=false").routeId("oss")
                        .to("seda:hold");

                // seda hands the on completions of the exchange over to this route, which holds the exchange of a.txt
                from("seda:hold")
                        .process(e -> {
                            if ("a.txt".equals(e.getIn().getHeader(OSSHeaders.OBJECT_KEY, String.class))) {
                                inRoute.countDown();
                                release.await(20, TimeUnit.SECONDS);
                            }
                        });
            }
        });
        OSSConsumer consumer = ossConsumer();
        OSSEndpoint endpoint = (OSSEndpoint) consumer.getEndpoint();

        assertThatThrownBy(() -> consumer.poll()).isSameAs(error);
        assertThat(inRoute.await(20, TimeUnit.SECONDS)).as("the exchange of a.txt did not reach the seda route").isTrue();

        // the seda route still holds the exchange of a.txt
        consumer.poll();
        assertThat(gets("a.txt")).as("the next poll consumed a.txt again while its exchange was in flight").isEqualTo(1);

        release.countDown();
        // the on completion of the exchange still releases a.txt after the Error, and a later poll consumes it again
        await().atMost(20, TimeUnit.SECONDS).until(() -> !endpoint.getInProgress().contains("a.txt"));
        consumer.poll();
        assertThat(gets("a.txt")).as("a later poll did not consume a.txt again once its exchange was done").isEqualTo(2);
    }

    @Test
    void streamIsAbortedAndThenClosedWhenAnErrorFailsTheCreationOfTheExchange() throws Exception {
        keys.add("a.txt");
        // with includeBody=false the stream stays unread, and the creation of the exchange then reads the eTag
        NoClassDefFoundError error = new NoClassDefFoundError("made/up/Name");
        InputStream stream = Mockito.mock(InputStream.class);
        GetObjectResult result = Mockito.mock(GetObjectResult.class);
        Mockito.when(result.body()).thenReturn(stream);
        Mockito.when(result.eTag()).thenThrow(error);
        results.put("a.txt", result);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&startScheduler=false&includeBody=false").routeId("oss")
                        .to("mock:result");
            }
        });

        assertThatThrownBy(() -> ossConsumer().poll()).isSameAs(error);
        // the consumer aborts the stream, and then closes it
        InOrder order = Mockito.inOrder(result, stream);
        order.verify(result).abort();
        order.verify(stream).close();
    }

    private OSSConsumer ossConsumer() {
        return (OSSConsumer) context.getRoute("oss").getConsumer();
    }

    private int gets(String key) {
        AtomicInteger n = gets.get(key);
        return n != null ? n.get() : 0;
    }

    private OSSClient ossClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenAnswer(i -> {
            List<ObjectSummary> contents = keys.stream().map(key -> {
                ObjectSummary summary = Mockito.mock(ObjectSummary.class);
                Mockito.when(summary.key()).thenReturn(key);
                return summary;
            }).toList();
            ListObjectsV2Result result = Mockito.mock(ListObjectsV2Result.class);
            Mockito.when(result.contents()).thenReturn(contents);
            return result;
        });
        Mockito.when(client.getObject(Mockito.any(GetObjectRequest.class))).thenAnswer(i -> {
            String key = i.<GetObjectRequest> getArgument(0).key();
            gets.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
            Error error = errors.remove(key);
            if (error != null) {
                throw error;
            }
            GetObjectResult preset = results.get(key);
            if (preset != null) {
                return preset;
            }
            GetObjectResult result = Mockito.mock(GetObjectResult.class);
            Mockito.when(result.body()).thenReturn(new ByteArrayInputStream(key.getBytes(StandardCharsets.UTF_8)));
            return result;
        });
        Mockito.when(client.deleteObject(Mockito.any(DeleteObjectRequest.class))).thenAnswer(i -> {
            keys.remove(i.<DeleteObjectRequest> getArgument(0).key());
            return null;
        });
        return client;
    }
}
