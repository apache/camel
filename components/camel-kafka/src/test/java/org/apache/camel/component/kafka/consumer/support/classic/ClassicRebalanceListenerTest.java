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
package org.apache.camel.component.kafka.consumer.support.classic;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.component.kafka.KafkaConfiguration;
import org.apache.camel.component.kafka.SeekPolicy;
import org.apache.camel.component.kafka.consumer.CommitManager;
import org.apache.camel.support.processor.state.MemoryStateRepository;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * With a cooperative assignor (CooperativeStickyAssignor) or the consumer group protocol, a rebalance passes only the
 * partitions it added to onPartitionsAssigned, and the consumer keeps reading the partitions it already had. The seek
 * of seekTo and offsetRepository must then only move the added partitions.
 */
class ClassicRebalanceListenerTest {

    private static final TopicPartition KEPT = new TopicPartition("myTopic", 0);
    private static final TopicPartition ADDED = new TopicPartition("myTopic", 1);

    private Consumer<?, ?> consumer;
    private KafkaConfiguration configuration;

    @BeforeEach
    void setUp() {
        consumer = mock(Consumer.class);
        // the consumer owns both partitions after the rebalance, but only ADDED was assigned by it
        when(consumer.assignment()).thenReturn(Set.of(KEPT, ADDED));
        configuration = new KafkaConfiguration();
    }

    private ClassicRebalanceListener listener() {
        return new ClassicRebalanceListener("thread-1", configuration, mock(CommitManager.class), consumer);
    }

    @Test
    void seekToBeginningOnlyMovesTheAssignedPartitions() {
        configuration.setSeekTo(SeekPolicy.BEGINNING);

        listener().onPartitionsAssigned(List.of(ADDED));

        verify(consumer).seekToBeginning(List.of(ADDED));
        verify(consumer, never()).seekToBeginning(Set.of(KEPT, ADDED));
    }

    @Test
    void seekToEndOnlyMovesTheAssignedPartitions() {
        configuration.setSeekTo(SeekPolicy.END);

        listener().onPartitionsAssigned(List.of(ADDED));

        verify(consumer).seekToEnd(List.of(ADDED));
        verify(consumer, never()).seekToEnd(Set.of(KEPT, ADDED));
    }

    @Test
    void rebalanceWithoutAddedPartitionsDoesNotSeek() {
        configuration.setSeekTo(SeekPolicy.BEGINNING);

        // a cooperative rebalance calls onPartitionsAssigned even when it added no partition
        listener().onPartitionsAssigned(List.of());

        verify(consumer, never()).seekToBeginning(anyCollection());
    }

    @Test
    void offsetRepositoryOnlyMovesTheAssignedPartitions() {
        MemoryStateRepository repository = new MemoryStateRepository();
        repository.setState(OffsetPartitionAssignmentAdapter.serializeOffsetKey(KEPT), "10");
        repository.setState(OffsetPartitionAssignmentAdapter.serializeOffsetKey(ADDED), "20");
        configuration.setOffsetRepository(repository);

        listener().onPartitionsAssigned(List.of(ADDED));

        verify(consumer).seek(ADDED, 21L);
        verify(consumer, never()).seek(eq(KEPT), anyLong());
    }

    @Test
    void seekPolicyAdapterKeepsTheOneArgumentConstructor() {
        SeekPolicyPartitionAssignmentAdapter adapter = new SeekPolicyPartitionAssignmentAdapter(SeekPolicy.BEGINNING);
        adapter.setConsumer(consumer);

        adapter.handlePartitionAssignment(List.of(ADDED));
        verify(consumer).seekToBeginning(List.of(ADDED));

        adapter.handlePartitionAssignment(List.of(ADDED));
        verify(consumer, times(1)).seekToBeginning(anyCollection());
    }

    @Test
    void seekToIsAppliedOnlyOnTheFirstAssignmentOfAPartition() {
        configuration.setSeekTo(SeekPolicy.BEGINNING);
        Set<TopicPartition> seekToApplied = ConcurrentHashMap.newKeySet();
        ClassicRebalanceListener first = new ClassicRebalanceListener(
                "thread-1", configuration, mock(CommitManager.class), consumer, seekToApplied);

        first.onPartitionsAssigned(List.of(KEPT));
        verify(consumer).seekToBeginning(List.of(KEPT));
        // the fetcher thread marks the partition after its first records are polled
        seekToApplied.add(KEPT);

        first.onPartitionsAssigned(List.of(KEPT));
        verify(consumer, times(1)).seekToBeginning(anyCollection());

        ClassicRebalanceListener otherThread = new ClassicRebalanceListener(
                "thread-2", configuration, mock(CommitManager.class), consumer, seekToApplied);
        otherThread.onPartitionsAssigned(List.of(KEPT, ADDED));
        verify(consumer).seekToBeginning(List.of(ADDED));
    }

    @Test
    void seekToIsAppliedAgainWhenThePartitionMovesBeforeTheFirstPoll() {
        configuration.setSeekTo(SeekPolicy.BEGINNING);
        Set<TopicPartition> seekToApplied = ConcurrentHashMap.newKeySet();
        Consumer<?, ?> firstConsumer = mock(Consumer.class);
        Consumer<?, ?> secondConsumer = mock(Consumer.class);
        ClassicRebalanceListener first = new ClassicRebalanceListener(
                "thread-1", configuration, mock(CommitManager.class), firstConsumer, seekToApplied);
        ClassicRebalanceListener second = new ClassicRebalanceListener(
                "thread-2", configuration, mock(CommitManager.class), secondConsumer, seekToApplied);

        first.onPartitionsAssigned(List.of(KEPT));
        verify(firstConsumer).seekToBeginning(List.of(KEPT));
        // rebalance before thread-1 polled any record of KEPT
        first.onPartitionsRevoked(List.of(KEPT));

        second.onPartitionsAssigned(List.of(KEPT));
        verify(secondConsumer).seekToBeginning(List.of(KEPT));
    }

    @Test
    void seekToIsNotAppliedAgainAfterThePartitionWasPolled() {
        configuration.setSeekTo(SeekPolicy.BEGINNING);
        Set<TopicPartition> seekToApplied = ConcurrentHashMap.newKeySet();
        Consumer<?, ?> firstConsumer = mock(Consumer.class);
        Consumer<?, ?> secondConsumer = mock(Consumer.class);
        ClassicRebalanceListener first = new ClassicRebalanceListener(
                "thread-1", configuration, mock(CommitManager.class), firstConsumer, seekToApplied);
        ClassicRebalanceListener second = new ClassicRebalanceListener(
                "thread-2", configuration, mock(CommitManager.class), secondConsumer, seekToApplied);

        first.onPartitionsAssigned(List.of(KEPT));
        verify(firstConsumer).seekToBeginning(List.of(KEPT));
        seekToApplied.add(KEPT);
        first.onPartitionsRevoked(List.of(KEPT));

        second.onPartitionsAssigned(List.of(KEPT));
        verify(secondConsumer, never()).seekToBeginning(anyCollection());
    }

    @Test
    void fourArgumentListenerAppliesSeekToOnlyOnce() {
        configuration.setSeekTo(SeekPolicy.BEGINNING);

        ClassicRebalanceListener fourArg = listener();
        fourArg.onPartitionsAssigned(List.of(KEPT));
        verify(consumer).seekToBeginning(List.of(KEPT));

        fourArg.onPartitionsAssigned(List.of(KEPT));
        verify(consumer, times(1)).seekToBeginning(anyCollection());
    }

    @Test
    void eagerRebalanceMovesAllPartitions() {
        configuration.setSeekTo(SeekPolicy.BEGINNING);

        // an eager assignor (RangeAssignor) revokes everything and assigns all the partitions of the consumer again
        listener().onPartitionsAssigned(List.of(KEPT, ADDED));

        // first assignment of these partitions: every partition of the consumer is moved
        verify(consumer).seekToBeginning(argThat(partitions -> Set.copyOf(partitions).equals(Set.of(KEPT, ADDED))));
    }

    @Test
    void eagerRebalanceDoesNotSeekPartitionsAlreadyAssigned() {
        configuration.setSeekTo(SeekPolicy.BEGINNING);
        Set<TopicPartition> seekToApplied = ConcurrentHashMap.newKeySet();
        ClassicRebalanceListener listener = new ClassicRebalanceListener(
                "thread-1", configuration, mock(CommitManager.class), consumer, seekToApplied);

        listener.onPartitionsAssigned(List.of(KEPT, ADDED));
        verify(consumer).seekToBeginning(argThat(partitions -> Set.copyOf(partitions).equals(Set.of(KEPT, ADDED))));
        seekToApplied.add(KEPT);
        seekToApplied.add(ADDED);

        // the same partitions are assigned again after an eager rebalance: seekTo is not applied again
        listener.onPartitionsAssigned(List.of(KEPT, ADDED));
        verify(consumer, times(1)).seekToBeginning(anyCollection());
    }
}
