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

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.PollingConsumerPollStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.S3Exception;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * With fileName and deleteAfterRead (the default), the object is gone after it is consumed: the later polls find
 * nothing to consume instead of failing with NoSuchKey on every poll. Other errors (NoSuchBucket, 403 AccessDenied)
 * still fail the poll.
 */
class AWS2S3ConsumerFileNameTest extends CamelTestSupport {

    private final AtomicInteger committedPolls = new AtomicInteger();
    private final AtomicInteger failedPolls = new AtomicInteger();
    private FakeS3Server s3;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        s3 = new FakeS3Server("bkt");
        s3.start();
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("countPolls", new PollingConsumerPollStrategy() {
            @Override
            public boolean begin(Consumer consumer, Endpoint endpoint) {
                return true;
            }

            @Override
            public void commit(Consumer consumer, Endpoint endpoint, int polledMessages) {
                committedPolls.incrementAndGet();
            }

            @Override
            public boolean rollback(Consumer consumer, Endpoint endpoint, int retryCounter, Exception e) {
                failedPolls.incrementAndGet();
                return false;
            }
        });
        return context;
    }

    @AfterEach
    void stopServer() {
        if (s3 != null) {
            s3.stop();
        }
    }

    private String s3Uri(String bucket, String options) {
        return "aws2-s3://" + bucket + "?accessKey=xxx&secretKey=yyy&region=us-east-1&overrideEndpoint=true&forcePathStyle=true"
               + "&uriEndpointOverride=" + s3.endpoint() + options;
    }

    private AWS2S3Consumer startRoute(String bucket, String options) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(s3Uri(bucket, options)).routeId("s3")
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });
        return (AWS2S3Consumer) context.getRoute("s3").getConsumer();
    }

    @Test
    void pollsAfterTheObjectWasDeletedConsumeNothing() throws Exception {
        s3.put("a.txt", "hello");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("hello");

        startRoute("bkt", "&delay=10&fileName=a.txt&pollStrategy=#countPolls");

        mock.assertIsSatisfied();
        await().atMost(20, TimeUnit.SECONDS).until(() -> !s3.contains("a.txt"));
        int polls = committedPolls.get() + failedPolls.get();
        // several polls after the object was deleted
        await().atMost(20, TimeUnit.SECONDS).until(() -> committedPolls.get() + failedPolls.get() >= polls + 3);

        assertEquals(0, failedPolls.get(), "a poll failed after the object was deleted");
        mock.assertIsSatisfied();
    }

    @Test
    void pollOfMissingObjectWithIgnoreBodyConsumesNothing() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(AWS2S3Constants.KEY, "a.txt");
        AWS2S3Consumer consumer = startRoute("bkt", "&startScheduler=false&fileName=a.txt&ignoreBody=true");
        AWS2S3Endpoint endpoint = consumer.getEndpoint();

        assertEquals(0, consumer.poll());
        assertFalse(endpoint.getInProgressRepository().contains("a.txt"), "a.txt is still in progress");

        s3.put("a.txt", "hello");
        assertEquals(1, consumer.poll());
        mock.assertIsSatisfied();
        assertFalse(s3.contains("a.txt"), "a.txt was not deleted after read");

        assertEquals(0, consumer.poll());
        assertFalse(endpoint.getInProgressRepository().contains("a.txt"), "a.txt is still in progress");
    }

    @Test
    void pollWithFileNameStillFailsOnNoSuchBucket() throws Exception {
        AWS2S3Consumer consumer = startRoute("missing", "&startScheduler=false&fileName=a.txt");
        AWS2S3Endpoint endpoint = consumer.getEndpoint();

        assertThrows(NoSuchBucketException.class, consumer::poll);
        assertFalse(endpoint.getInProgressRepository().contains("a.txt"), "a.txt is still in progress");
    }

    @Test
    void pollWithFileNameStillFailsOnAccessDenied() throws Exception {
        s3.refuseGets("a.txt");
        AWS2S3Consumer consumer = startRoute("bkt", "&startScheduler=false&fileName=a.txt");
        AWS2S3Endpoint endpoint = consumer.getEndpoint();

        S3Exception e = assertThrows(S3Exception.class, consumer::poll);
        assertEquals(403, e.statusCode());
        assertFalse(endpoint.getInProgressRepository().contains("a.txt"), "a.txt is still in progress");
    }

    @Test
    void pollWithFileNameAndIgnoreBodyStillFailsOnAccessDenied() throws Exception {
        s3.refuseGets("a.txt");
        AWS2S3Consumer consumer = startRoute("bkt", "&startScheduler=false&fileName=a.txt&ignoreBody=true");
        AWS2S3Endpoint endpoint = consumer.getEndpoint();

        S3Exception e = assertThrows(S3Exception.class, consumer::poll);
        assertEquals(403, e.statusCode());
        assertFalse(endpoint.getInProgressRepository().contains("a.txt"), "a.txt is still in progress");
    }

    @Test
    void pollWithFileNameAndIgnoreBodyStillFailsOnNoSuchBucket() throws Exception {
        AWS2S3Consumer consumer = startRoute("missing", "&startScheduler=false&fileName=a.txt&ignoreBody=true");
        AWS2S3Endpoint endpoint = consumer.getEndpoint();

        assertThrows(NoSuchBucketException.class, consumer::poll);
        assertFalse(endpoint.getInProgressRepository().contains("a.txt"), "a.txt is still in progress");
        assertEquals(1, s3.headBuckets("missing"));
    }

    @Test
    void pollWithFileNameAndIgnoreBodyChecksBucketOnceWhenMissing() throws Exception {
        AWS2S3Consumer consumer = startRoute("bkt", "&startScheduler=false&fileName=a.txt&ignoreBody=true");
        AWS2S3Endpoint endpoint = consumer.getEndpoint();

        assertEquals(0, consumer.poll());
        assertEquals(0, consumer.poll());
        assertFalse(endpoint.getInProgressRepository().contains("a.txt"), "a.txt is still in progress");
        assertEquals(1, s3.headBuckets("bkt"));
    }

    @Test
    void pollWithFileNameAndIgnoreBodyKeepsEmptyPollWhenHeadBucketIsForbidden() throws Exception {
        s3.refuseHeadBucket("bkt");
        AWS2S3Consumer consumer = startRoute("bkt", "&startScheduler=false&fileName=a.txt&ignoreBody=true");
        AWS2S3Endpoint endpoint = consumer.getEndpoint();

        assertEquals(0, consumer.poll());
        assertEquals(0, consumer.poll());
        assertFalse(endpoint.getInProgressRepository().contains("a.txt"), "a.txt is still in progress");
        assertEquals(1, s3.headBuckets("bkt"));
    }
}
