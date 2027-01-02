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
package org.apache.camel.component.iggy;

import java.io.Closeable;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.component.iggy.client.IggyClientFactory;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.iggy.client.blocking.ConsumerGroupsClient;
import org.apache.iggy.client.blocking.IggyBaseClient;
import org.apache.iggy.consumergroup.ConsumerGroupAssignment;
import org.apache.iggy.consumergroup.ConsumerGroupDetails;
import org.apache.iggy.identifier.ConsumerId;
import org.apache.iggy.identifier.StreamId;
import org.apache.iggy.identifier.TopicId;
import org.apache.iggy.message.Message;
import org.apache.iggy.message.MessageHeader;
import org.apache.iggy.message.MessageId;
import org.apache.iggy.message.PolledMessages;
import org.apache.iggy.message.PollingStrategy;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * With autoCommit=false the consumer keeps the offset of each partition itself, from startingOffset on. The Iggy client
 * is a mock that answers a poll as the Iggy server 0.9.0 does; no Iggy server is needed. See IggyAutoCommitDisabledIT
 * for the same with a server.
 */
class IggyAutoCommitDisabledTest {

    private static final String URI
            = "iggy:topic?streamName=stream&autoCreateStream=false&autoCreateTopic=false&consumerGroupName=group"
              + "&pollBatchSize=2&autoCommit=false";
    // the partition id in the answer to a poll of a partition that the server has given to another member
    private static final long NOT_OWNED = 0xFFFF_FFFFL;

    private final List<String> received = new CopyOnWriteArrayList<>();
    // the offsets of the messages of each partition
    private final Map<Long, List<Integer>> partitions = new ConcurrentHashMap<>();
    private final AtomicInteger clients = new AtomicInteger();
    private volatile List<Long> assigned = List.of(0L, 1L);
    private volatile boolean member = true;

    @Test
    void testEachPartitionHasAnOffset() throws Exception {
        partition(0, 0, 1, 2, 3, 4);
        partition(1, 0, 1, 2);

        consume("", () -> {
            awaitReceived("0-0", "0-1", "0-2", "0-3", "0-4", "1-0", "1-1", "1-2");
            partitions.get(1L).add(3);
            awaitReceived("0-0", "0-1", "0-2", "0-3", "0-4", "1-0", "1-1", "1-2", "1-3");
        });
    }

    @Test
    void testStartingOffsetOfEachPartition() throws Exception {
        partition(0, 0, 1, 2, 3, 4);
        partition(1, 0, 1, 2, 3);

        consume("&startingOffset=3", () -> awaitReceived("0-3", "0-4", "1-3"));
    }

    @Test
    void testOffsetsOfDeletedMessagesAreMissing() throws Exception {
        partition(0, 5, 6, 7, 20, 21, 22);
        partition(1);

        consume("", () -> awaitReceived("0-5", "0-6", "0-7", "0-20", "0-21", "0-22"));
    }

    @Test
    void testPartitionThatMovesToAnotherMember() throws Exception {
        partition(0, 0, 1);
        partition(1, 0, 1);

        consume("", () -> {
            awaitReceived("0-0", "0-1", "1-0", "1-1");
            assigned = List.of(1L);
            partitions.get(0L).add(2);
            partitions.get(1L).add(2);
            awaitReceived("0-0", "0-1", "1-0", "1-1", "1-2");
            // and back
            assigned = List.of(0L, 1L);
            awaitReceived("0-0", "0-1", "0-2", "1-0", "1-1", "1-2");
        });
        assertThat(clients).hasValue(1);
    }

    @Test
    void testNewClientJoinsWhenTheServerNoLongerKnowsTheMember() throws Exception {
        partition(0, 0, 1);
        partition(1, 0);

        consume("", () -> {
            awaitReceived("0-0", "0-1", "1-0");
            member = false;
            await().atMost(20, TimeUnit.SECONDS).until(() -> clients.get() > 1);
            partitions.get(0L).add(2);
            // the offsets do not belong to a client
            awaitReceived("0-0", "0-1", "0-2", "1-0");
        });
    }

    private void partition(long id, Integer... offsets) {
        partitions.put(id, new CopyOnWriteArrayList<>(offsets));
    }

    private void awaitReceived(String... bodies) {
        await().atMost(20, TimeUnit.SECONDS)
                .untilAsserted(() -> assertThat(received).containsExactlyInAnyOrder(bodies));
    }

    private void consume(String options, Runnable test) throws Exception {
        try (MockedConstruction<IggyClientFactory> factories = mockConstruction(IggyClientFactory.class,
                withSettings().defaultAnswer(CALLS_REAL_METHODS),
                (factory, context) -> doAnswer(invocation -> newClient()).when(factory).create());
             CamelContext context = new DefaultCamelContext()) {
            context.start();
            Consumer consumer = context.getEndpoint(URI + options)
                    .createConsumer(exchange -> received.add(exchange.getIn().getBody(String.class)));
            consumer.start();
            test.run();
            consumer.stop();
        }
    }

    private IggyBaseClient newClient() {
        clients.incrementAndGet();
        // stubOnly: the consumer polls all the time, and the mock must not record each call
        IggyBaseClient client = mock(IggyBaseClient.class,
                withSettings().extraInterfaces(Closeable.class).defaultAnswer(RETURNS_DEEP_STUBS).stubOnly());

        ConsumerGroupsClient groups = client.consumerGroups();
        when(groups.getConsumerGroup(any(StreamId.class), any(TopicId.class), any(ConsumerId.class)))
                .thenReturn(Optional.of(new ConsumerGroupDetails(0L, "group", 2L, 1L, List.of())));
        doAnswer(invocation -> {
            member = true;
            return null;
        }).when(groups).joinConsumerGroup(any(StreamId.class), any(TopicId.class), any(ConsumerId.class));
        when(groups.syncConsumerGroup(any(StreamId.class), any(TopicId.class), any(ConsumerId.class)))
                .thenAnswer(invocation -> member
                        ? Optional.of(new ConsumerGroupAssignment(1, assigned)) : Optional.empty());
        when(client.messages().pollMessages(any(StreamId.class), any(TopicId.class), any(), any(), any(), any(),
                anyBoolean())).thenAnswer(invocation -> {
                    Optional<Long> partition = invocation.getArgument(2);
                    PollingStrategy strategy = invocation.getArgument(4);
                    Long count = invocation.getArgument(5);
                    return poll(partition.orElseThrow(), strategy.value().intValue(), count);
                });
        return client;
    }

    private PolledMessages poll(long partition, int offset, long count) {
        if (!member || !assigned.contains(partition)) {
            return new PolledMessages(NOT_OWNED, BigInteger.ZERO, 0L, List.of());
        }
        List<Message> messages = partitions.get(partition).stream().filter(o -> o >= offset).limit(count)
                .map(o -> message(o, partition + "-" + o)).toList();
        return new PolledMessages(partition, BigInteger.ZERO, (long) messages.size(), messages);
    }

    private static Message message(int offset, String body) {
        MessageHeader header = new MessageHeader(
                BigInteger.ZERO, MessageId.serverGenerated(), BigInteger.valueOf(offset), BigInteger.ZERO,
                BigInteger.ZERO, 0L, (long) body.length(), BigInteger.ZERO);
        return new Message(header, body.getBytes(), Map.of());
    }
}
