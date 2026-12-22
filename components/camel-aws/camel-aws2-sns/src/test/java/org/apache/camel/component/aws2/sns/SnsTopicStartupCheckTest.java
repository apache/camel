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
package org.apache.camel.component.aws2.sns;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.SnsServiceClientConfiguration;
import software.amazon.awssdk.services.sns.model.ListTopicsRequest;
import software.amazon.awssdk.services.sns.model.ListTopicsResponse;
import software.amazon.awssdk.services.sns.model.Topic;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The checks of the topic when the endpoint and the producer start.
 */
public class SnsTopicStartupCheckTest {

    private static final String ARN_PREFIX = "arn:aws:sns:us-east-1:541925086079:";

    @Test
    public void missingTopicFailsAtStart() {
        PagedTopicsClient client = new PagedTopicsClient(List.of("Topic1", "Topic2"), List.of("Topic3"));

        Exception e = assertThrows(Exception.class,
                () -> startRoute(client, "aws2-sns://MissingTopic?amazonSNSClient=#client&region=us-east-1"));

        Throwable cause = rootCause(e);
        assertTrue(cause instanceof IllegalArgumentException, "Unexpected cause: " + cause);
        assertTrue(cause.getMessage().contains("MissingTopic"), cause.getMessage());
        assertTrue(cause.getMessage().contains("autoCreateTopic"), cause.getMessage());
        assertEquals(2, client.listCalls.get());
    }

    @Test
    public void lookupStopsAtThePageWithTheTopic() throws Exception {
        PagedTopicsClient client = new PagedTopicsClient(List.of("Topic1", "MyTopic"), List.of("Topic3"), List.of("Topic4"));

        CamelContext context = startRoute(client, "aws2-sns://MyTopic?amazonSNSClient=#client");
        try {
            Sns2Endpoint endpoint = context.getEndpoint("aws2-sns://MyTopic?amazonSNSClient=#client", Sns2Endpoint.class);
            assertEquals(ARN_PREFIX + "MyTopic", endpoint.getConfiguration().getTopicArn());
            assertEquals(1, client.listCalls.get());
        } finally {
            context.stop();
        }
    }

    @Test
    public void fifoTopicWithoutMessageGroupIdStrategyFailsAtStart() {
        PagedTopicsClient client = new PagedTopicsClient();

        Exception e = assertThrows(Exception.class,
                () -> startRoute(client, "aws2-sns://" + ARN_PREFIX + "Order.fifo?amazonSNSClient=#client"));

        Throwable cause = rootCause(e);
        assertTrue(cause instanceof IllegalArgumentException, "Unexpected cause: " + cause);
        assertTrue(cause.getMessage().contains("Order.fifo"), cause.getMessage());
        assertTrue(cause.getMessage().contains("messageGroupIdStrategy"), cause.getMessage());
    }

    @Test
    public void fifoTopicWithMessageGroupIdStrategyStarts() {
        PagedTopicsClient client = new PagedTopicsClient();

        assertDoesNotThrow(() -> startRoute(client,
                "aws2-sns://" + ARN_PREFIX + "Order.fifo?amazonSNSClient=#client&messageGroupIdStrategy=useExchangeId")
                .stop());
    }

    @Test
    public void fifoTopicInBatchModeStartsWithoutMessageGroupIdStrategy() {
        PagedTopicsClient client = new PagedTopicsClient();

        assertDoesNotThrow(() -> startRoute(client,
                "aws2-sns://" + ARN_PREFIX + "Order.fifo?amazonSNSClient=#client&batchEnabled=true")
                .stop());
    }

    private static CamelContext startRoute(SnsClient client, String uri) throws Exception {
        CamelContext context = new DefaultCamelContext();
        try {
            context.getRegistry().bind("client", client);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").to(uri);
                }
            });
            context.start();
        } catch (Exception e) {
            context.stop();
            throw e;
        }
        return context;
    }

    private static Throwable rootCause(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }

    /**
     * Lists the topics in pages, and counts the calls.
     */
    private static final class PagedTopicsClient implements SnsClient {

        private final List<List<String>> pages;
        private final AtomicInteger listCalls = new AtomicInteger();

        @SafeVarargs
        PagedTopicsClient(List<String>... pages) {
            this.pages = List.of(pages);
        }

        @Override
        public ListTopicsResponse listTopics(ListTopicsRequest request) {
            listCalls.incrementAndGet();
            int page = ObjectHelper.isEmpty(request.nextToken()) ? 0 : Integer.parseInt(request.nextToken());
            ListTopicsResponse.Builder builder = ListTopicsResponse.builder();
            if (page < pages.size()) {
                builder.topics(pages.get(page).stream().map(name -> Topic.builder().topicArn(ARN_PREFIX + name).build())
                        .toList());
            }
            if (page + 1 < pages.size()) {
                builder.nextToken(String.valueOf(page + 1));
            }
            return builder.build();
        }

        @Override
        public SnsServiceClientConfiguration serviceClientConfiguration() {
            return null;
        }

        @Override
        public String serviceName() {
            return SERVICE_NAME;
        }

        @Override
        public void close() {
            // noop
        }
    }
}
