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
package org.apache.camel.component.google.pubsub;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.api.core.ApiFutures;
import com.google.api.core.SettableApiFuture;
import com.google.api.gax.rpc.UnaryCallable;
import com.google.cloud.pubsub.v1.AckReplyConsumer;
import com.google.cloud.pubsub.v1.stub.SubscriberStub;
import com.google.protobuf.ByteString;
import com.google.protobuf.Empty;
import com.google.protobuf.Timestamp;
import com.google.pubsub.v1.AcknowledgeRequest;
import com.google.pubsub.v1.PubsubMessage;
import com.google.pubsub.v1.PullRequest;
import com.google.pubsub.v1.PullResponse;
import com.google.pubsub.v1.ReceivedMessage;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.google.pubsub.consumer.CamelMessageReceiver;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies that both the asynchronous and synchronous pull consumers set {@link Exchange#MESSAGE_TIMESTAMP} from the
 * Pub/Sub message publish time (CAMEL-28764).
 */
class GooglePubsubMessageTimestampTest extends CamelTestSupport {

    private final SettableApiFuture<PullResponse> pending = SettableApiFuture.create();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        AtomicInteger pulls = new AtomicInteger();
        Timestamp syncPublishTime = Timestamp.newBuilder().setSeconds(1_700_000_000L).setNanos(789_123_000).build();
        @SuppressWarnings("unchecked")
        UnaryCallable<PullRequest, PullResponse> pullCallable = mock(UnaryCallable.class);
        when(pullCallable.futureCall(any(PullRequest.class))).thenAnswer(invocation -> {
            if (pulls.incrementAndGet() == 1) {
                return ApiFutures.immediateFuture(PullResponse.newBuilder()
                        .addReceivedMessages(received("ack-1", "m1", syncPublishTime))
                        .addReceivedMessages(received("ack-2", "m2", null))
                        .build());
            }
            // no more messages; cancelled when the test ends
            return pending;
        });
        @SuppressWarnings("unchecked")
        UnaryCallable<AcknowledgeRequest, Empty> acknowledgeCallable = mock(UnaryCallable.class);
        when(acknowledgeCallable.call(any(AcknowledgeRequest.class))).thenReturn(Empty.getDefaultInstance());

        SubscriberStub stub = mock(SubscriberStub.class);
        when(stub.pullCallable()).thenReturn(pullCallable);
        when(stub.acknowledgeCallable()).thenReturn(acknowledgeCallable);

        GooglePubsubComponent component = new GooglePubsubComponent() {
            @Override
            public SubscriberStub getSubscriberStub(GooglePubsubEndpoint googlePubsubEndpoint) {
                return stub;
            }
        };
        component.setAuthenticate(false);
        context.addComponent("google-pubsub", component);
        return context;
    }

    @AfterEach
    void cancelPull() {
        pending.cancel(true);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("google-pubsub:test-project:test-subscription"
                     + "?synchronousPull=true&concurrentConsumers=1&maxMessagesPerPoll=2&maxDeliveryAttempts=0")
                        .routeId("syncPull").autoStartup(false)
                        .to("mock:result");
            }
        };
    }

    @Test
    void asynchronousConsumerSetsMessageTimestampFromPublishTime() throws Exception {
        Timestamp publishTime = Timestamp.newBuilder().setSeconds(1_700_000_000L).setNanos(456_789_000).build();
        long expectedMillis = 1_700_000_000_456L;
        GooglePubsubEndpoint endpoint = context.getEndpoint("google-pubsub:test-project:test-subscription",
                GooglePubsubEndpoint.class);
        List<Exchange> exchanges = new CopyOnWriteArrayList<>();
        GooglePubsubConsumer consumer = (GooglePubsubConsumer) endpoint.createConsumer(exchanges::add);
        CamelMessageReceiver receiver = new CamelMessageReceiver(consumer, endpoint, exchanges::add);

        receiver.receiveMessage(PubsubMessage.newBuilder()
                .setMessageId("m1")
                .setData(ByteString.copyFromUtf8("hello"))
                .setPublishTime(publishTime)
                .build(), mock(AckReplyConsumer.class));

        assertEquals(1, exchanges.size());
        Exchange exchange = exchanges.get(0);
        assertEquals(Exchange.MESSAGE_TIMESTAMP, GooglePubsubConstants.MESSAGE_TIMESTAMP);
        assertEquals(expectedMillis, exchange.getMessage().getMessageTimestamp());
        assertEquals(expectedMillis, exchange.getMessage().getHeader(GooglePubsubConstants.MESSAGE_TIMESTAMP));
        assertEquals(publishTime, exchange.getMessage().getHeader(GooglePubsubConstants.PUBLISH_TIME));
    }

    @Test
    void asynchronousConsumerOmitsMessageTimestampWhenPublishTimeNotSet() throws Exception {
        GooglePubsubEndpoint endpoint = context.getEndpoint("google-pubsub:test-project:test-subscription",
                GooglePubsubEndpoint.class);
        List<Exchange> exchanges = new CopyOnWriteArrayList<>();
        GooglePubsubConsumer consumer = (GooglePubsubConsumer) endpoint.createConsumer(exchanges::add);
        CamelMessageReceiver receiver = new CamelMessageReceiver(consumer, endpoint, exchanges::add);

        receiver.receiveMessage(PubsubMessage.newBuilder()
                .setMessageId("m2")
                .setData(ByteString.copyFromUtf8("hello"))
                .build(), mock(AckReplyConsumer.class));

        assertEquals(1, exchanges.size());
        Exchange exchange = exchanges.get(0);
        assertNull(exchange.getMessage().getHeader(GooglePubsubConstants.MESSAGE_TIMESTAMP));
        assertEquals(0L, exchange.getMessage().getMessageTimestamp());
    }

    @Test
    void synchronousPullConsumerSetsMessageTimestampFromPublishTime() throws Exception {
        Timestamp expectedPublishTime = Timestamp.newBuilder().setSeconds(1_700_000_000L).setNanos(789_123_000).build();
        long expectedMillis = 1_700_000_000_789L;
        MockEndpoint result = getMockEndpoint("mock:result");
        result.expectedMessageCount(2);

        context.getRouteController().startRoute("syncPull");
        MockEndpoint.assertIsSatisfied(context);
        context.getRouteController().stopRoute("syncPull");

        List<Exchange> exchanges = result.getExchanges();
        Exchange withTimestamp = exchanges.get(0);
        assertEquals(expectedMillis, withTimestamp.getMessage().getMessageTimestamp());
        assertEquals(expectedMillis, withTimestamp.getMessage().getHeader(GooglePubsubConstants.MESSAGE_TIMESTAMP));
        assertEquals(expectedPublishTime, withTimestamp.getMessage().getHeader(GooglePubsubConstants.PUBLISH_TIME));

        Exchange withoutTimestamp = exchanges.get(1);
        assertNull(withoutTimestamp.getMessage().getHeader(GooglePubsubConstants.MESSAGE_TIMESTAMP));
        assertEquals(0L, withoutTimestamp.getMessage().getMessageTimestamp());
    }

    @Test
    void headerFilterStrategyFiltersMessageTimestampOutbound() {
        Exchange exchange = new DefaultExchange(context);
        assertTrue(new GooglePubsubHeaderFilterStrategy(false)
                .applyFilterToCamelHeaders(GooglePubsubConstants.MESSAGE_TIMESTAMP, 1_700_000_000_456L, exchange));
        assertTrue(new GooglePubsubHeaderFilterStrategy(true)
                .applyFilterToCamelHeaders(GooglePubsubConstants.MESSAGE_TIMESTAMP, 1_700_000_000_456L, exchange));
    }

    private static ReceivedMessage received(String ackId, String messageId, Timestamp publishTime) {
        PubsubMessage.Builder messageBuilder = PubsubMessage.newBuilder()
                .setMessageId(messageId)
                .setData(ByteString.copyFromUtf8("body of " + messageId));
        if (publishTime != null) {
            messageBuilder.setPublishTime(publishTime);
        }
        return ReceivedMessage.newBuilder()
                .setAckId(ackId)
                .setMessage(messageBuilder)
                .build();
    }
}
