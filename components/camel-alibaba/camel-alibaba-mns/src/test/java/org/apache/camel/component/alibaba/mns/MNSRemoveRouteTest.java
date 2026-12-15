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
package org.apache.camel.component.alibaba.mns;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.aliyun.mns.client.CloudQueue;
import com.aliyun.mns.client.MNSClient;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The producer and the consumer of an endpoint share the client that the endpoint created. Removing the consumer route
 * does not close the client that the producer route still sends with. The endpoint closes the client once the test
 * removes both routes, or stops Camel.
 */
class MNSRemoveRouteTest extends CamelTestSupport {

    private final TestConfiguration testConfiguration = new TestConfiguration();
    private final String queueName = testConfiguration.getProperty("queue");
    private final String uri = "alibaba-mns:" + queueName;
    // the clients that the endpoint created, in the order of their creation, and those that are closed
    private final List<MNSClient> clients = new CopyOnWriteArrayList<>();
    private final Set<MNSClient> closed = ConcurrentHashMap.newKeySet();
    // the queue that every client returns, and the number of polls of the consumers on it
    private final CloudQueue queue = mock(CloudQueue.class);
    private final AtomicInteger polls = new AtomicInteger();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        when(queue.popMessage()).thenAnswer(i -> {
            polls.incrementAndGet();
            return null;
        });

        MNSEndpoint endpoint = new MNSEndpoint(uri, context.getComponent("alibaba-mns", MNSComponent.class)) {
            @Override
            MNSClient createClient() {
                return newClient();
            }
        };
        endpoint.setQueueName(queueName);
        endpoint.setInitialDelay(0);
        endpoint.setDelay(50);
        context.addEndpoint(uri, endpoint);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:send").routeId("producer").to(uri);
                from(uri).routeId("consumer").to("mock:consumer");
            }
        };
    }

    @Test
    void removeConsumerRoute() throws Exception {
        assertThat(send("a").getException()).isNull();

        context.getRouteController().stopRoute("consumer");
        context.removeRoute("consumer");

        assertThat(send("b").getException()).isNull();
        assertThat(clients).as("the producer sends with a client that the endpoint created after its stop").hasSize(1);
        assertThat(closed).as("the producer route still uses the client").isEmpty();
    }

    @Test
    void removeConsumerRouteThenAddItAgain() throws Exception {
        assertThat(send("a").getException()).isNull();

        context.getRouteController().stopRoute("consumer");
        context.removeRoute("consumer");
        int pollsBefore = polls.get();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri).routeId("consumer2").to("mock:consumer2");
            }
        });
        await().atMost(20, TimeUnit.SECONDS).until(() -> polls.get() > pollsBefore);

        assertThat(send("b").getException()).isNull();
        // the re-added consumer takes the client that the endpoint kept during its stop
        assertThat(clients).as("the re-added consumer polls with the client of the producer").hasSize(1);
        assertThat(closed).isEmpty();
    }

    @Test
    void removeBothRoutesClosesTheClient() throws Exception {
        context.getRouteController().stopRoute("consumer");
        context.removeRoute("consumer");
        assertThat(send("a").getException()).isNull();

        context.getRouteController().stopRoute("producer");
        context.removeRoute("producer");

        assertThat(clients).isNotEmpty()
                .as("a client that the endpoint created is still open after both routes are removed")
                .allMatch(closed::contains);
    }

    @Test
    void stopCamelClosesTheClient() throws Exception {
        context.getRouteController().stopRoute("consumer");
        context.removeRoute("consumer");
        assertThat(send("a").getException()).isNull();

        context.stop();

        assertThat(clients).isNotEmpty()
                .as("a client that the endpoint created is still open after Camel stopped")
                .allMatch(closed::contains);
    }

    private Exchange send(String body) {
        return template.send("direct:send", exchange -> exchange.getIn().setBody(body));
    }

    private MNSClient newClient() {
        MNSClient client = mock(MNSClient.class);
        when(client.getQueueRef(queueName)).thenReturn(queue);
        doAnswer(i -> closed.add(client)).when(client).close();
        clients.add(client);
        return client;
    }
}
