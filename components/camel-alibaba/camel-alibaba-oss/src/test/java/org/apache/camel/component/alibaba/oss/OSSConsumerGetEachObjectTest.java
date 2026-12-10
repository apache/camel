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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.exceptions.OperationException;
import com.aliyun.sdk.service.oss2.exceptions.ServiceException;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The consumer gets each listed object right before it routes the exchange of the object. So the objects of a poll are
 * not all in memory, or all open as streams, at the same time. The consumer starts no scheduler. Each test calls
 * {@code poll()} itself, and the routes run on the thread of the test.
 */
class OSSConsumerGetEachObjectTest extends CamelTestSupport {

    // the objects of the fake bucket, by key, which the listing returns in the order of their keys
    private final Map<String, byte[]> objects = new ConcurrentSkipListMap<>();
    // the objects that the fake bucket deletes right after the listing, as another consumer would
    private final Set<String> deletedAfterListing = ConcurrentHashMap.newKeySet();
    // the objects whose get the fake bucket refuses with 403
    private final Set<String> forbidden = ConcurrentHashMap.newKeySet();
    // the number of objects that the fake client gave
    private final AtomicInteger gets = new AtomicInteger();
    // the streams that the fake client gave, in the order of the gets
    private final List<TrackingInputStream> streams = new CopyOnWriteArrayList<>();
    // for each get, the keys of the objects whose streams were still open
    private final List<List<String>> openStreamsAtEachGet = new CopyOnWriteArrayList<>();
    // what happened in a poll, in order: the exchanges that the route got, and the calls of the exception handler
    private final List<String> events = new CopyOnWriteArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("ossClient", ossClient());
        context.getRegistry().bind("recordEvents", new ExceptionHandler() {
            @Override
            public void handleException(Throwable exception) {
                events.add("handled " + exception.getMessage());
            }

            @Override
            public void handleException(String message, Throwable exception) {
                events.add("handled " + message);
            }

            @Override
            public void handleException(String message, Exchange exchange, Throwable exception) {
                events.add("handled " + message);
            }
        });
        return context;
    }

    @Test
    void eachObjectIsGotRightBeforeItsExchangeIsRouted() throws Exception {
        objects.put("a.txt", bytes("a"));
        objects.put("b.txt", bytes("b"));
        objects.put("c.txt", bytes("c"));
        List<Integer> getsWhenRouted = new CopyOnWriteArrayList<>();
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "b", "c");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&startScheduler=false").routeId("oss")
                        .process(e -> getsWhenRouted.add(gets.get()))
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        assertThat(ossConsumer().poll()).isEqualTo(3);

        mock.assertIsSatisfied();
        assertThat(getsWhenRouted).as("the number of objects that the consumer got when it routed each exchange")
                .containsExactly(1, 2, 3);
    }

    @Test
    void streamIsClosedBeforeTheNextObjectIsGot() throws Exception {
        objects.put("a.bin", bytes("a"));
        objects.put("b.bin", bytes("b"));
        objects.put("c.bin", bytes("c"));
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(3);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // the route does not read the streams, and it ends on the thread of the consumer
                from("alibaba-oss:bucket?ossClient=#ossClient&startScheduler=false&includeBody=false").routeId("oss")
                        .streamCache(false)
                        .to("mock:result");
            }
        });

        assertThat(ossConsumer().poll()).isEqualTo(3);

        mock.assertIsSatisfied();
        assertThat(openStreamsAtEachGet).as("the objects whose streams were open when the consumer got each object")
                .containsExactly(List.of(), List.of(), List.of());
    }

    @Test
    void batchPropertiesCountTheListedObjects() throws Exception {
        objects.put("a.txt", bytes("a"));
        objects.put("b.txt", bytes("b"));
        objects.put("c.txt", bytes("c"));
        // the consumer finds out that b.txt no longer exists only when it gets it
        deletedAfterListing.add("b.txt");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("a", "c");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&startScheduler=false").routeId("oss")
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        // the poll counts the objects that it did not skip
        assertThat(ossConsumer().poll()).isEqualTo(2);

        mock.assertIsSatisfied();
        assertThat(mock.getReceivedExchanges()).extracting(OSSConsumerGetEachObjectTest::batchProperties)
                .as("the batch properties of the exchanges")
                .containsExactly("a.txt: index 0, size 3, complete false", "c.txt: index 2, size 3, complete true");
    }

    @Test
    void failedGetReachesTheExceptionHandlerAfterTheOtherExchangesOfThePoll() throws Exception {
        objects.put("a.txt", bytes("a"));
        objects.put("b.txt", bytes("b"));
        objects.put("c.txt", bytes("c"));
        forbidden.add("a.txt");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&startScheduler=false&exceptionHandler=#recordEvents")
                        .routeId("oss")
                        .process(e -> events.add("routed " + e.getIn().getHeader(OSSHeaders.OBJECT_KEY)));
            }
        });

        assertThat(ossConsumer().poll()).isEqualTo(2);

        assertThat(events).containsExactly("routed b.txt", "routed c.txt",
                "handled Error getting object a.txt from bucket bucket. The object is skipped for this poll.");
    }

    private OSSConsumer ossConsumer() {
        return (OSSConsumer) context.getRoute("oss").getConsumer();
    }

    private static byte[] bytes(String content) {
        return content.getBytes(StandardCharsets.UTF_8);
    }

    private static String batchProperties(Exchange exchange) {
        return exchange.getIn().getHeader(OSSHeaders.OBJECT_KEY) + ": index " + exchange.getProperty(Exchange.BATCH_INDEX)
               + ", size " + exchange.getProperty(Exchange.BATCH_SIZE)
               + ", complete " + exchange.getProperty(Exchange.BATCH_COMPLETE);
    }

    private OSSClient ossClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenAnswer(i -> {
            List<ObjectSummary> contents = objects.keySet().stream().map(key -> {
                ObjectSummary summary = Mockito.mock(ObjectSummary.class);
                Mockito.when(summary.key()).thenReturn(key);
                return summary;
            }).toList();
            objects.keySet().removeAll(deletedAfterListing);
            ListObjectsV2Result result = Mockito.mock(ListObjectsV2Result.class);
            Mockito.when(result.contents()).thenReturn(contents);
            return result;
        });
        Mockito.when(client.getObject(Mockito.any(GetObjectRequest.class))).thenAnswer(i -> {
            String key = i.<GetObjectRequest> getArgument(0).key();
            if (!objects.containsKey(key)) {
                throw new OperationException("GetObject", ServiceException.newBuilder().statusCode(404).build());
            }
            if (forbidden.contains(key)) {
                throw new OperationException("GetObject", ServiceException.newBuilder().statusCode(403).build());
            }
            gets.incrementAndGet();
            openStreamsAtEachGet.add(streams.stream().filter(s -> !s.isClosed()).map(TrackingInputStream::key).toList());
            TrackingInputStream stream = new TrackingInputStream(key, objects.get(key));
            streams.add(stream);
            GetObjectResult result = Mockito.mock(GetObjectResult.class);
            Mockito.when(result.body()).thenReturn(stream);
            Mockito.when(result.contentLength()).thenReturn((long) objects.get(key).length);
            return result;
        });
        return client;
    }

    /**
     * The stream of the content of an object. It records its key, and whether the consumer closed it.
     */
    private static final class TrackingInputStream extends ByteArrayInputStream {

        private final String key;
        private volatile boolean closed;

        TrackingInputStream(String key, byte[] content) {
            super(content);
            this.key = key;
        }

        String key() {
            return key;
        }

        boolean isClosed() {
            return closed;
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
