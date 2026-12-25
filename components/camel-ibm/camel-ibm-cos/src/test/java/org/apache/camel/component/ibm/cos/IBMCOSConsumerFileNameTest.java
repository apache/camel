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
package org.apache.camel.component.ibm.cos;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.ibm.cloud.objectstorage.auth.AWSStaticCredentialsProvider;
import com.ibm.cloud.objectstorage.auth.BasicAWSCredentials;
import com.ibm.cloud.objectstorage.client.builder.AwsClientBuilder;
import com.ibm.cloud.objectstorage.services.s3.AmazonS3;
import com.ibm.cloud.objectstorage.services.s3.AmazonS3ClientBuilder;
import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.PollingConsumerPollStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * With fileName and deleteAfterRead (the default), the object is gone after it is consumed: the later polls find
 * nothing to consume instead of failing on every poll.
 */
class IBMCOSConsumerFileNameTest extends CamelTestSupport {

    private final AtomicInteger committedPolls = new AtomicInteger();
    private final AtomicInteger failedPolls = new AtomicInteger();
    private FakeS3Server s3;
    private AmazonS3 cosClient;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        s3 = new FakeS3Server("bkt");
        s3.start();
        cosClient = AmazonS3ClientBuilder.standard()
                .withCredentials(new AWSStaticCredentialsProvider(new BasicAWSCredentials("xxx", "yyy")))
                .withEndpointConfiguration(new AwsClientBuilder.EndpointConfiguration(s3.endpoint(), "us-south"))
                .withPathStyleAccessEnabled(true)
                .build();
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("cos", cosClient);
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
        if (cosClient != null) {
            cosClient.shutdown();
        }
        if (s3 != null) {
            s3.stop();
        }
    }

    @Test
    void pollsAfterTheObjectWasDeletedConsumeNothing() throws Exception {
        s3.put("a.txt", "hello");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("hello");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("ibm-cos://bkt?cosClient=#cos&delay=10&fileName=a.txt&pollStrategy=#countPolls")
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        mock.assertIsSatisfied();
        await().atMost(20, TimeUnit.SECONDS).until(() -> !s3.contains("a.txt"));
        int polls = committedPolls.get() + failedPolls.get();
        // several polls after the object was deleted
        await().atMost(20, TimeUnit.SECONDS).until(() -> committedPolls.get() + failedPolls.get() >= polls + 3);

        assertEquals(0, failedPolls.get(), "a poll failed after the object was deleted");
        mock.assertIsSatisfied();
    }
}
