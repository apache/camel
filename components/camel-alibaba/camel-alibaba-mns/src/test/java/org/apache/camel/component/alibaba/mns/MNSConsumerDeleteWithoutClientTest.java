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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.aliyun.mns.client.CloudQueue;
import com.aliyun.mns.client.MNSClient;
import com.aliyun.mns.model.Message;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * With {@code deleteAfterRead}, the consumer deletes the message once its exchange completes. Removing the consumer
 * route can close the client of the endpoint before that. The consumer then passes an {@code IllegalStateException}
 * with a clear message to its exception handler.
 * <p>
 * The scheduler of the consumer is not started: the test calls {@code poll()} itself.
 */
class MNSConsumerDeleteWithoutClientTest extends CamelTestSupport {

    private final TestConfiguration testConfiguration = new TestConfiguration();
    private final String queueName = testConfiguration.getProperty("queue");
    private final String uri = "alibaba-mns:" + queueName;
    private final CloudQueue queue = mock(CloudQueue.class);
    private final List<Throwable> handled = new CopyOnWriteArrayList<>();
    private final CountDownLatch inRoute = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        Message message = new Message("hello");
        message.setMessageId("m-1");
        message.setReceiptHandle("handle-1");
        when(queue.popMessage()).thenReturn(message);

        MNSEndpoint endpoint = new MNSEndpoint(uri, context.getComponent("alibaba-mns", MNSComponent.class)) {
            @Override
            MNSClient createClient() {
                MNSClient client = mock(MNSClient.class);
                when(client.getQueueRef(queueName)).thenReturn(queue);
                return client;
            }
        };
        endpoint.setQueueName(queueName);
        endpoint.setStartScheduler(false);
        endpoint.setExceptionHandler(new ExceptionHandler() {
            @Override
            public void handleException(Throwable exception) {
                handled.add(exception);
            }

            @Override
            public void handleException(String message, Throwable exception) {
                handled.add(exception);
            }

            @Override
            public void handleException(String message, Exchange exchange, Throwable exception) {
                handled.add(exception);
            }
        });
        context.addEndpoint(uri, endpoint);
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
                from(uri).routeId("consumer").to("seda:hold");

                // seda hands the on completions of the exchange over to this route, such as the delete of the message
                from("seda:hold")
                        .process(e -> {
                            inRoute.countDown();
                            release.await(20, TimeUnit.SECONDS);
                        });
            }
        };
    }

    @Test
    void deleteWithoutClientGoesToTheExceptionHandler() throws Exception {
        MNSConsumer consumer = (MNSConsumer) context.getRoute("consumer").getConsumer();
        assertThat(consumer.poll()).isEqualTo(1);
        assertThat(inRoute.await(20, TimeUnit.SECONDS)).as("the message was not consumed").isTrue();

        // the exchange of the message is still held in the seda route
        context.getRouteController().stopRoute("consumer");
        context.removeRoute("consumer");
        release.countDown();

        await().atMost(20, TimeUnit.SECONDS).until(() -> !handled.isEmpty());
        assertThat(handled).hasSize(1);
        assertThat(handled.get(0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The endpoint has no client to delete the message with. The message becomes visible again"
                            + " after the visibility timeout of the queue.");
        verify(queue, never()).deleteMessage(anyString());
    }
}
