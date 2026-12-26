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
package org.apache.camel.component.aws2.s3;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.PollingConsumerPollStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The consumer keeps the objects whose exchanges are being processed in its in-progress repository: with fileName, an
 * object still in flight is not consumed again by the next poll, a get of a missing object does not leave it in
 * progress, and the objects of a batch that a stopping consumer does not process are consumed when the route is started
 * again, and their object streams are closed and their exchanges released. With ignoreBody=true the object stream is
 * closed when the exchange is created, and with fileName it is closed when the exchange cannot be created.
 */
class AWS2S3ConsumerInProgressTest extends CamelTestSupport {

    private final CountDownLatch inRoute = new CountDownLatch(1);
    private final CountDownLatch twoPolls = new CountDownLatch(2);
    private final CountDownLatch failedPoll = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private FakeS3Server s3;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        s3 = new FakeS3Server("bkt");
        s3.start();
        CamelContext context = super.createCamelContext();
        // counts the polls that completed (the exchanges of the poll were handed to the route)
        context.getRegistry().bind("countPolls", new PollingConsumerPollStrategy() {
            @Override
            public boolean begin(Consumer consumer, Endpoint endpoint) {
                return true;
            }

            @Override
            public void commit(Consumer consumer, Endpoint endpoint, int polledMessages) {
                twoPolls.countDown();
            }

            @Override
            public boolean rollback(Consumer consumer, Endpoint endpoint, int retryCounter, Exception e) {
                failedPoll.countDown();
                return false;
            }
        });
        return context;
    }

    @AfterEach
    void stopServer() {
        release.countDown();
        if (s3 != null) {
            s3.stop();
        }
    }

    private String s3Uri(String options) {
        return "aws2-s3://bkt?accessKey=xxx&secretKey=yyy&region=us-east-1&overrideEndpoint=true&forcePathStyle=true"
               + "&uriEndpointOverride=" + s3.endpoint() + "&delay=10" + options;
    }

    @Test
    void objectInFlightIsNotConsumedAgainWithFileName() throws Exception {
        s3.put("a.txt", "hello");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("hello");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(s3Uri("&fileName=a.txt&pollStrategy=#countPolls"))
                        .to("seda:hold");

                // seda hands the on completions (the delete) over to this route
                from("seda:hold")
                        .process(e -> {
                            inRoute.countDown();
                            release.await(20, TimeUnit.SECONDS);
                        })
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        assertTrue(inRoute.await(20, TimeUnit.SECONDS), "the object was not consumed");
        // the second poll has completed while the first exchange is still held in the seda route
        assertTrue(twoPolls.await(20, TimeUnit.SECONDS), "the consumer did not poll again");
        int gets = s3.gets("a.txt");
        release.countDown();

        assertEquals(1, gets, "a.txt was consumed again by a later poll while its first exchange was still in flight");
        mock.assertIsSatisfied();
    }

    @Test
    void objectWithFileNameIsConsumedOnceItExists() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("hello");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(s3Uri("&fileName=a.txt&pollStrategy=#countPolls"))
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        // the get answers NoSuchKey while the object does not exist: the polls consume nothing, and must not leave
        // the object in progress
        assertTrue(twoPolls.await(20, TimeUnit.SECONDS), "the consumer did not poll the missing object");
        assertEquals(1, failedPoll.getCount(), "a poll of the missing object failed");
        s3.put("a.txt", "hello");

        mock.assertIsSatisfied();
    }

    @Test
    void objectsOfAStoppedBatchAreConsumedAfterRestart() throws Exception {
        s3.put("a.txt", "a");
        s3.put("b.txt", "b");
        s3.put("c.txt", "c");
        AtomicBoolean first = new AtomicBoolean(true);
        MockEndpoint mock = getMockEndpoint("mock:result");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(s3Uri("")).routeId("s3")
                        .process(e -> {
                            if (first.compareAndSet(true, false)) {
                                // stop the route while the first exchange of the batch is processed, and wait until
                                // the consumer does not process the rest of the batch
                                AWS2S3Consumer consumer = (AWS2S3Consumer) context.getRoute("s3").getConsumer();
                                CompletableFuture.runAsync(() -> {
                                    try {
                                        context.getRouteController().stopRoute("s3");
                                    } catch (Exception ex) {
                                        throw new RuntimeCamelException(ex);
                                    }
                                });
                                await().atMost(20, TimeUnit.SECONDS).until(() -> !consumer.isBatchAllowed());
                            }
                        })
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        mock.expectedBodiesReceived("a");
        mock.assertIsSatisfied();
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> context.getRouteController().getRouteStatus("s3") == ServiceStatus.Stopped);
        // each object is got right before its exchange is routed, so the stopping consumer did not get the others
        assertEquals(0, s3.gets("b.txt") + s3.gets("c.txt"), "the objects that were not routed were got");

        mock.reset();
        mock.expectedBodiesReceivedInAnyOrder("b", "c");
        context.getRouteController().startRoute("s3");

        mock.assertIsSatisfied();
    }

    @Test
    void notProcessedExchangesReleaseTheirObjects() throws Exception {
        AWS2S3Endpoint endpoint = context.getEndpoint(s3Uri("&includeBody=false"), AWS2S3Endpoint.class);
        List<Boolean> closedWhenReleased = new ArrayList<>();
        AtomicBoolean closed = new AtomicBoolean();
        // never started, so the consumer does not process any exchange of the batch
        AWS2S3Consumer consumer = new AWS2S3Consumer(endpoint, exchange -> {
        }) {
            @Override
            public void releaseExchange(Exchange exchange, boolean autoRelease) {
                closedWhenReleased.add(closed.get());
                super.releaseExchange(exchange, autoRelease);
            }
        };
        endpoint.getInProgressRepository().add("b.txt");
        Exchange exchange = endpoint.createExchange();
        exchange.setProperty(AWS2S3Constants.KEY, "b.txt");
        exchange.getIn().setBody(new ByteArrayInputStream("b".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() {
                closed.set(true);
            }
        });
        Queue<Object> batch = new LinkedList<>();
        batch.add(exchange);

        consumer.processBatch(batch);

        assertFalse(endpoint.getInProgressRepository().contains("b.txt"), "b.txt is still in progress");
        assertTrue(closed.get(), "the object stream of b.txt was not closed");
        // released to the exchange factory, after the stream was closed as a pooled exchange is reset when released
        assertEquals(List.of(true), closedWhenReleased, "the exchange of b.txt was not released after closing its stream");
    }

    @Test
    void ignoredBodyStreamIsClosed() throws Exception {
        AWS2S3Endpoint endpoint = context.getEndpoint(s3Uri("&includeBody=false&ignoreBody=true"), AWS2S3Endpoint.class);
        AWS2S3Consumer consumer = (AWS2S3Consumer) endpoint.createConsumer(exchange -> {
        });
        AtomicBoolean closed = new AtomicBoolean();
        InputStream content = new ByteArrayInputStream("b".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() {
                closed.set(true);
            }
        };

        Exchange exchange = consumer.createExchange(
                new ResponseInputStream<>(GetObjectResponse.builder().eTag("tag").build(), content), "b.txt");

        // the stream is not the body, so nothing else can close it (an exchange that is never routed does not even
        // run the on completion of autocloseBody)
        assertTrue(closed.get(), "the object stream of b.txt was not closed");
        assertEquals("tag", exchange.getIn().getHeader(AWS2S3Constants.E_TAG));
        assertEquals("b.txt", exchange.getIn().getHeader(AWS2S3Constants.KEY));
    }

    @Test
    void objectStreamIsClosedWhenTheExchangeOfAFileNamePollCannotBeCreated() {
        AWS2S3Endpoint endpoint = context.getEndpoint(s3Uri("&fileName=a.txt"), AWS2S3Endpoint.class);
        AtomicBoolean closed = new AtomicBoolean();
        // the download of the object fails while its content is read into the body (includeBody=true)
        InputStream content = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("connection reset");
            }

            @Override
            public void close() {
                closed.set(true);
            }
        };
        S3Client client = new S3Client() {
            @Override
            public ResponseInputStream<GetObjectResponse> getObject(GetObjectRequest request) {
                return new ResponseInputStream<>(GetObjectResponse.builder().eTag("tag").build(), content);
            }

            @Override
            public String serviceName() {
                return SERVICE_NAME;
            }

            @Override
            public void close() {
                // noop
            }
        };
        AWS2S3Consumer consumer = new AWS2S3Consumer(endpoint, exchange -> {
        }) {
            @Override
            protected S3Client getAmazonS3Client() {
                return client;
            }
        };

        RuntimeCamelException e = assertThrows(RuntimeCamelException.class, consumer::poll);

        assertInstanceOf(IOException.class, e.getCause());
        assertEquals("connection reset", e.getCause().getMessage());
        assertFalse(endpoint.getInProgressRepository().contains("a.txt"), "a.txt is still in progress");
        // nothing else has a reference to the stream, so its connection would never be released
        assertTrue(closed.get(), "the object stream of a.txt was not closed");
    }
}
