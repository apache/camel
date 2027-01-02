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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.component.iggy.client.IggyClientFactory;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.iggy.client.blocking.ConsumerGroupsClient;
import org.apache.iggy.client.blocking.IggyBaseClient;
import org.apache.iggy.consumergroup.ConsumerGroupAssignment;
import org.apache.iggy.consumergroup.ConsumerGroupDetails;
import org.apache.iggy.consumeroffset.ConsumerOffsetInfo;
import org.apache.iggy.identifier.ConsumerId;
import org.apache.iggy.identifier.StreamId;
import org.apache.iggy.identifier.TopicId;
import org.apache.iggy.message.Message;
import org.apache.iggy.message.PolledMessages;
import org.apache.iggy.message.PollingKind;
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
 * The pollingStrategy option says where a consumer group without a stored offset starts. The Iggy client is a mock that
 * answers a poll as the Iggy server 0.9.0 does; no Iggy server is needed. See IggyPollingStrategyIT for the same with a
 * server.
 */
class IggyPollingStrategyTest {

    private static final String URI
            = "iggy:topic?streamName=stream&autoCreateStream=false&autoCreateTopic=false&consumerGroupName=group"
              + "&pollBatchSize=2&pollingStrategy=";
    // the partition id in the answer to a poll of a partition that the server has given to another member
    private static final long NOT_OWNED = 0xFFFF_FFFFL;

    private final List<String> received = new CopyOnWriteArrayList<>();
    private final Map<PollingKind, Integer> polls = new ConcurrentHashMap<>();
    private final List<List<String>> partitions = new ArrayList<>();
    private final Map<Long, Integer> storedOffsets = new ConcurrentHashMap<>();
    private volatile List<Long> assigned = List.of(0L);
    private volatile List<Long> assignedLater;
    private volatile int notOwnedAnswers;
    private int nextPartition;

    @Test
    void testFirstStartsWithTheFirstMessage() throws Exception {
        partition("a0", "a1", "a2", "a3", "a4");

        consume("first", () -> {
            awaitReceived("a0", "a1", "a2", "a3", "a4");
            partitions.get(0).addAll(List.of("a5", "a6", "a7"));
            awaitReceived("a0", "a1", "a2", "a3", "a4", "a5", "a6", "a7");
        });
    }

    @Test
    void testFirstContinuesAfterTheStoredOffset() throws Exception {
        partition("a0", "a1", "a2", "a3", "a4");
        storedOffsets.put(0L, 1);

        consume("first", () -> awaitReceived("a2", "a3", "a4"));
    }

    @Test
    void testLastStartsWithTheLastMessages() throws Exception {
        partition("a0", "a1", "a2", "a3", "a4");

        consume("last", () -> {
            awaitReceived("a3", "a4");
            partitions.get(0).addAll(List.of("a5", "a6", "a7"));
            awaitReceived("a3", "a4", "a5", "a6", "a7");
        });
        assertThat(polls).containsEntry(PollingKind.Last, 1);
    }

    @Test
    void testLastContinuesAfterTheStoredOffset() throws Exception {
        partition("a0", "a1", "a2", "a3", "a4");
        storedOffsets.put(0L, 0);

        consume("last", () -> awaitReceived("a1", "a2", "a3", "a4"));
        assertThat(polls).doesNotContainKey(PollingKind.Last);
    }

    @Test
    void testLastOnAnEmptyPartitionSkipsNothing() throws Exception {
        partition();

        consume("last", () -> {
            // the consumer has found the partition empty
            await().atMost(20, TimeUnit.SECONDS).until(() -> polls.containsKey(PollingKind.Next));
            partitions.get(0).addAll(List.of("a0", "a1", "a2", "a3", "a4"));
            awaitReceived("a0", "a1", "a2", "a3", "a4");
        });
    }

    @Test
    void testLastOfAPartitionThatTheConsumerGetsLater() throws Exception {
        partition("a0", "a1", "a2");
        partition("b0", "b1", "b2");

        assignedLater = List.of(0L, 1L);

        consume("last", () -> awaitReceived("a1", "a2", "b1", "b2"));
    }

    @Test
    void testLastOfAPartitionThatIsNotOwnedYet() throws Exception {
        partition("a0", "a1", "a2");
        notOwnedAnswers = 2;

        consume("last", () -> awaitReceived("a1", "a2"));
    }

    private void partition(String... messages) {
        partitions.add(new CopyOnWriteArrayList<>(messages));
    }

    private void awaitReceived(String... bodies) {
        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> assertThat(received).containsExactly(bodies));
    }

    private void consume(String strategy, Runnable test) throws Exception {
        try (MockedConstruction<IggyClientFactory> factories = mockConstruction(IggyClientFactory.class,
                withSettings().defaultAnswer(CALLS_REAL_METHODS),
                (factory, context) -> doAnswer(invocation -> newClient()).when(factory).create());
             CamelContext context = new DefaultCamelContext()) {
            context.start();
            Consumer consumer = context.getEndpoint(URI + strategy)
                    .createConsumer(exchange -> received.add(exchange.getIn().getBody(String.class)));
            consumer.start();
            test.run();
            consumer.stop();
        }
    }

    private IggyBaseClient newClient() {
        // stubOnly: the consumer polls all the time, and the mock must not record each call
        IggyBaseClient client = mock(IggyBaseClient.class,
                withSettings().extraInterfaces(Closeable.class).defaultAnswer(RETURNS_DEEP_STUBS).stubOnly());

        ConsumerGroupDetails group = new ConsumerGroupDetails(0L, "group", (long) partitions.size(), 1L, List.of());
        ConsumerGroupsClient groups = client.consumerGroups();
        when(groups.getConsumerGroup(any(StreamId.class), any(TopicId.class), any(ConsumerId.class)))
                .thenReturn(Optional.of(group));
        when(groups.syncConsumerGroup(any(StreamId.class), any(TopicId.class), any(ConsumerId.class)))
                .thenAnswer(invocation -> {
                    List<Long> answer = assigned;
                    if (assignedLater != null && !received.isEmpty()) {
                        // right after the answer, so the consumer does not know it at its next poll
                        assigned = assignedLater;
                    }
                    return Optional.of(new ConsumerGroupAssignment(1, answer));
                });
        when(client.consumerOffsets().getConsumerOffset(any(StreamId.class), any(TopicId.class), any(), any()))
                .thenAnswer(invocation -> {
                    Optional<Long> partition = invocation.getArgument(2);
                    return Optional.ofNullable(storedOffsets.get(partition.orElseThrow()))
                            .map(stored -> new ConsumerOffsetInfo(
                                    partition.get(), BigInteger.ZERO, BigInteger.valueOf(stored)));
                });
        when(client.messages().pollMessages(any(StreamId.class), any(TopicId.class), any(), any(), any(), any(),
                anyBoolean())).thenAnswer(invocation -> {
                    Optional<Long> partition = invocation.getArgument(2);
                    PollingStrategy strategy = invocation.getArgument(4);
                    Long count = invocation.getArgument(5);
                    return poll(partition, strategy.kind(), count.intValue());
                });
        return client;
    }

    private PolledMessages poll(Optional<Long> requested, PollingKind strategy, int count) {
        if (notOwnedAnswers > 0) {
            notOwnedAnswers--;
            return new PolledMessages(NOT_OWNED, BigInteger.ZERO, 0L, List.of());
        }
        // without a partition id, the client polls the assigned partitions in turn, here with the newest one first
        List<Long> mine = assigned.reversed();
        long partition = requested.orElseGet(() -> mine.get(nextPartition++ % mine.size()));
        List<String> all = List.copyOf(partitions.get((int) partition));
        int from = switch (strategy) {
            case First -> 0;
            case Last -> Math.max(0, all.size() - count);
            case Next -> storedOffsets.getOrDefault(partition, -1) + 1;
            default -> throw new IllegalArgumentException(strategy.name());
        };
        int to = Math.min(all.size(), from + count);
        List<Message> messages = all.subList(from, to).stream().map(Message::of).toList();
        if (!messages.isEmpty()) {
            storedOffsets.put(partition, to - 1);
        }
        polls.merge(strategy, 1, Integer::sum);
        return new PolledMessages(partition, BigInteger.valueOf(to), (long) messages.size(), messages);
    }
}
