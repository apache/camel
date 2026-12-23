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
package org.apache.camel.component.minio;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.MinioClient;
import io.minio.errors.MinioException;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The consumer closes the stream of each object right after it read the content into the body, whatever autoCloseBody
 * says, and it refuses at startup the listing options that the listing request rejects.
 * <p>
 * The scheduler of the consumer is not started: the tests call {@code poll()} themselves.
 */
class MinioConsumerOptionsTest extends CamelTestSupport {

    private FakeS3Server s3;
    private final Map<String, Boolean> closed = new ConcurrentHashMap<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        s3 = new FakeS3Server("inbox");
        s3.put("todo/a.txt", "hello");
        s3.start();
        CamelContext context = super.createCamelContext();
        MinioClient client = MinioClient.builder().endpoint(s3.endpoint()).credentials("xxx", "yyy")
                .region("us-east-1").build();
        context.getRegistry().bind("trackingClient", new TrackingClient(client));
        return context;
    }

    @AfterEach
    void stopServer() {
        if (s3 != null) {
            s3.stop();
        }
    }

    @Test
    void streamIsClosedWithAutoCloseBodyFalse() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("hello");
        MinioConsumer consumer = startRoute("&autoCloseBody=false&deleteAfterRead=false");

        assertEquals(1, consumer.poll());

        mock.assertIsSatisfied();
        assertEquals(Boolean.TRUE, closed.get("todo/a.txt"), "the stream of the object must be closed");
    }

    @Test
    void streamIsClosedBeforeTheRouteProcessesTheExchange() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("hello");
        // the route sees the content as a byte array, so the stream is closed before the route starts
        AtomicReference<Boolean> closedWhenRouted = new AtomicReference<>();
        mock.whenAnyExchangeReceived(exchange -> closedWhenRouted.set(closed.get("todo/a.txt")));
        MinioConsumer consumer = startRoute("&deleteAfterRead=false");

        assertEquals(1, consumer.poll());

        mock.assertIsSatisfied();
        assertEquals(Boolean.TRUE, closedWhenRouted.get(), "the stream must be closed when the route gets the exchange");
    }

    @Test
    void includeUserMetadataWithIncludeVersionsFailsTheStart() {
        assertStartFails("&includeUserMetadata=true&includeVersions=true");
    }

    @Test
    void includeUserMetadataWithUseVersion1FailsTheStart() {
        assertStartFails("&includeUserMetadata=true&useVersion1=true");
    }

    @Test
    void includeUserMetadataAloneStarts() throws Exception {
        // control: the version 2 listing supports the user metadata
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        MinioConsumer consumer = startRoute("&includeUserMetadata=true&deleteAfterRead=false");

        assertEquals(1, consumer.poll());

        mock.assertIsSatisfied();
    }

    private void assertStartFails(String options) {
        Exception e = assertThrows(Exception.class, () -> startRoute(options));

        boolean found = false;
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof IllegalArgumentException && t.getMessage().startsWith(
                    "includeUserMetadata cannot be used together with useVersion1 or includeVersions")) {
                found = true;
            }
        }
        assertTrue(found, () -> "unexpected exception: " + e);
        assertEquals(List.of(), s3.deletes());
    }

    private MinioConsumer startRoute(String options) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("minio://inbox?minioClient=#trackingClient&prefix=todo/&startScheduler=false" + options)
                        .routeId("minio")
                        .to("mock:result");
            }
        });
        return (MinioConsumer) context.getRoute("minio").getConsumer();
    }

    /**
     * Records whether the stream of each object got from the server was closed.
     */
    private final class TrackingClient extends MinioClient {

        TrackingClient(MinioClient client) {
            super(client);
        }

        @Override
        public GetObjectResponse getObject(GetObjectArgs args) throws MinioException {
            GetObjectResponse response = super.getObject(args);
            closed.put(args.object(), false);
            return new GetObjectResponse(
                    response.headers(), response.bucket(), response.region(), response.object(), response) {
                @Override
                public void close() throws IOException {
                    closed.put(args.object(), true);
                    super.close();
                }
            };
        }
    }
}
