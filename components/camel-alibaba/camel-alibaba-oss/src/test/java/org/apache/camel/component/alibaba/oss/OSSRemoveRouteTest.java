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

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.exceptions.OperationException;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.PutObjectRequest;
import com.aliyun.sdk.service.oss2.models.PutObjectResult;
import com.aliyun.sdk.service.oss2.transport.RequestException;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSOperations;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * The producer and the consumer of an endpoint share the client that the endpoint created. Removing the consumer route
 * does not close the client that the producer route still sends with. The endpoint closes the client once the test
 * removes both routes, or stops Camel.
 */
class OSSRemoveRouteTest extends CamelTestSupport {

    private static final String URI = "alibaba-oss:bucket";

    // the clients that the endpoint created, in the order of their creation
    private final List<StubClient> clients = new CopyOnWriteArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        OSSEndpoint endpoint = new OSSEndpoint(URI, "bucket", context.getComponent("alibaba-oss", OSSComponent.class)) {
            @Override
            OSSClient createClient() {
                StubClient client = new StubClient();
                clients.add(client);
                return client;
            }
        };
        endpoint.setOperation(OSSOperations.PUT_OBJECT);
        endpoint.setObjectName("a.txt");
        endpoint.setInitialDelay(0);
        endpoint.setDelay(50);
        context.addEndpoint(URI, endpoint);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:put").routeId("producer").to(URI);
                from(URI).routeId("consumer").to("mock:consumer");
            }
        };
    }

    @Test
    void removeConsumerRoute() throws Exception {
        assertThat(put("a").getException()).isNull();

        context.getRouteController().stopRoute("consumer");
        context.removeRoute("consumer");

        assertThat(put("b").getException()).as("the producer sends with a closed client").isNull();
        assertThat(clients).hasSize(1);
        assertThat(clients.get(0).isClosed()).as("the producer route still uses the client").isFalse();
    }

    @Test
    void removeConsumerRouteThenAddItAgain() throws Exception {
        assertThat(put("a").getException()).isNull();

        context.getRouteController().stopRoute("consumer");
        context.removeRoute("consumer");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(URI).routeId("consumer2").to("mock:consumer2");
            }
        });

        assertThat(put("b").getException()).as("the producer sends with a closed client").isNull();
        // the re-added consumer takes the client that the endpoint kept during its stop
        assertThat(clients).as("the re-added consumer uses the client of the producer").hasSize(1);
        assertThat(clients.get(0).isClosed()).isFalse();
    }

    @Test
    void removeBothRoutesClosesTheClient() throws Exception {
        context.getRouteController().stopRoute("consumer");
        context.removeRoute("consumer");
        // the first request of the producer comes after the removal
        assertThat(put("a").getException()).isNull();

        context.getRouteController().stopRoute("producer");
        context.removeRoute("producer");

        assertThat(clients).isNotEmpty()
                .as("a client that the endpoint created is still open after both routes are removed")
                .allMatch(StubClient::isClosed);
    }

    @Test
    void stopCamelClosesTheClient() throws Exception {
        context.getRouteController().stopRoute("consumer");
        context.removeRoute("consumer");
        // the first request of the producer comes after the removal
        assertThat(put("a").getException()).isNull();

        context.stop();

        assertThat(clients).isNotEmpty()
                .as("a client that the endpoint created is still open after Camel stopped")
                .allMatch(StubClient::isClosed);
    }

    private Exchange put(String body) {
        return template.send("direct:put", exchange -> exchange.getIn().setBody(body));
    }

    /**
     * A client that fails each request once it is closed, as an SDK client does. Closing an SDK client shuts down its
     * connection pool.
     */
    private static final class StubClient implements OSSClient {

        private final ListObjectsV2Result emptyListing = mock(ListObjectsV2Result.class);
        private volatile boolean closed;

        @Override
        public PutObjectResult putObject(PutObjectRequest request) {
            failIfClosed("PutObject");
            return mock(PutObjectResult.class);
        }

        @Override
        public ListObjectsV2Result listObjectsV2(ListObjectsV2Request request) {
            failIfClosed("ListObjectsV2");
            return emptyListing;
        }

        @Override
        public void close() {
            closed = true;
        }

        boolean isClosed() {
            return closed;
        }

        private void failIfClosed(String operation) {
            if (closed) {
                throw new OperationException(
                        operation,
                        new RequestException(
                                "Send request raised an exception",
                                new IllegalStateException("Connection pool shut down")));
            }
        }
    }
}
